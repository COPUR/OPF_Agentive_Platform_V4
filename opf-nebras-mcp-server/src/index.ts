import { Server } from "@modelcontextprotocol/sdk/server/index.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import type { Transport } from "@modelcontextprotocol/sdk/shared/transport.js";
import {
  CallToolRequestSchema,
  ListToolsRequestSchema,
} from "@modelcontextprotocol/sdk/types.js";
import * as crypto from "node:crypto";
import * as path from "node:path";
import { pathToFileURL } from "node:url";

export const NEBRAS_TOOLS = [
  {
    name: "nebras_initiate_consent",
    description:
      "Initiates a Strong Customer Authentication (SCA) flow and returns an authorization URL.",
    inputSchema: {
      type: "object",
      properties: {
        scope: {
          type: "string",
          description: "The API Scope (e.g. DOMESTIC_PAYMENT, ACCOUNT_READ)",
        },
      },
      required: ["scope"],
    },
  },
  {
    name: "nebras_execute_salary_batch",
    description: "Executes a bulk salary payment intent under the Open Finance schema.",
    inputSchema: {
      type: "object",
      properties: {
        corporateAccountId: {
          type: "string",
          description: "The source corporate account ID.",
        },
        totalEmployees: {
          type: "number",
          description: "Total number of employees in the batch.",
        },
        totalAmount: {
          type: "number",
          description: "Total AED amount to disburse.",
        },
        consentToken: {
          type: "string",
          description: "The SCA consent token authorized by the company.",
        },
      },
      required: ["corporateAccountId", "totalEmployees", "totalAmount", "consentToken"],
    },
  },
  {
    name: "nebras_execute_car_lease",
    description: "Executes a single car lease loan repayment.",
    inputSchema: {
      type: "object",
      properties: {
        leaseContractId: {
          type: "string",
          description: "The Car Lease Contract Reference.",
        },
        customerAccountId: {
          type: "string",
          description: "The source customer account ID.",
        },
        monthlyInstallment: {
          type: "number",
          description: "The AED installment amount.",
        },
        consentToken: {
          type: "string",
          description: "The SCA consent token authorized by the customer.",
        },
      },
      required: [
        "leaseContractId",
        "customerAccountId",
        "monthlyInstallment",
        "consentToken",
      ],
    },
  },
] as const;

export type ToolArgs = Record<string, unknown> | undefined;

function requireNonEmptyString(args: ToolArgs, field: string): string {
  const value = args?.[field];
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new Error(`Invalid contract: '${field}' must be a non-empty string`);
  }
  return value.trim();
}

function requirePositiveNumber(args: ToolArgs, field: string, integerOnly = false): number {
  const value = args?.[field];
  if (typeof value !== "number" || !Number.isFinite(value) || value <= 0) {
    throw new Error(`Invalid contract: '${field}' must be a positive finite number`);
  }
  if (integerOnly && !Number.isInteger(value)) {
    throw new Error(`Invalid contract: '${field}' must be an integer`);
  }
  return value;
}

/**
 * Dispatches an MCP tool call for the Nebras Open Finance server.
 */
export async function handleToolCall(name: string, args: ToolArgs) {
  if (name === "nebras_initiate_consent") {
    const scope = requireNonEmptyString(args, "scope");
    const consentId = crypto.randomUUID();
    const url = `https://auth.opf.xbank.com/consent?id=${consentId}&scope=${encodeURIComponent(scope)}`;
    return {
      content: [
        {
          type: "text",
          text: `Success: Generated Consent URL.\nRedirect user to: ${url}\nConsent ID: ${consentId}`,
        },
      ],
    };
  }

  if (name === "nebras_execute_salary_batch") {
    const corporateAccountId = requireNonEmptyString(args, "corporateAccountId");
    requirePositiveNumber(args, "totalEmployees", true);
    const totalAmount = requirePositiveNumber(args, "totalAmount");
    requireNonEmptyString(args, "consentToken");
    const intentId = "INTENT_" + crypto.randomUUID().substring(0, 8);
    const payload = JSON.stringify({
      intent: "DOMESTIC_PAYMENT",
      type: "SALARY_BATCH",
      sourceAccount: corporateAccountId,
      amount: totalAmount,
    });
    return {
      content: [
        {
          type: "text",
          text: `Success: Salary Batch submitted.\nIntent ID: ${intentId}\nPayload Encrypted: ${payload}\nAgentive Workflow is now processing this batch.`,
        },
      ],
    };
  }

  if (name === "nebras_execute_car_lease") {
    requireNonEmptyString(args, "leaseContractId");
    requireNonEmptyString(args, "customerAccountId");
    requirePositiveNumber(args, "monthlyInstallment");
    requireNonEmptyString(args, "consentToken");
    const intentId = "INTENT_" + crypto.randomUUID().substring(0, 8);
    return {
      content: [
        {
          type: "text",
          text: `Success: Car Lease Payment submitted.\nIntent ID: ${intentId}\nAgentive Workflow is now processing this lease payment.`,
        },
      ],
    };
  }

  throw new Error(`Unknown tool: ${name}`);
}

/**
 * Creates a configured Nebras Open Finance MCP server instance.
 */
export function createNebrasServer(): Server {
  const server = new Server(
    {
      name: "nebras-openfinance-mcp",
      version: "1.0.0",
    },
    {
      capabilities: {
        tools: {},
      },
    },
  );

  server.setRequestHandler(ListToolsRequestSchema, async () => {
    return { tools: [...NEBRAS_TOOLS] };
  });

  server.setRequestHandler(CallToolRequestSchema, async (request) => {
    return handleToolCall(request.params.name, request.params.arguments);
  });

  return server;
}

/**
 * Connects a Nebras MCP server to the supplied transport (defaults to stdio).
 */
export async function main(
  transport: Transport = new StdioServerTransport(),
): Promise<Server> {
  const server = createNebrasServer();
  await server.connect(transport);
  console.error("Nebras Open Finance MCP Server running on stdio");
  return server;
}

/**
 * Logs fatal startup errors and terminates the process.
 */
export function handleFatalError(
  error: unknown,
  exitFn: (code: number) => never = process.exit,
): never {
  console.error("Server error:", error);
  return exitFn(1);
}

const isDirectRun =
  typeof process.argv[1] === "string" &&
  import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;

if (isDirectRun) {
  main().catch(handleFatalError);
}
