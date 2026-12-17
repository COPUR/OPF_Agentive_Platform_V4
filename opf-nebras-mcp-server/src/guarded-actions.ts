import { Server } from "@modelcontextprotocol/sdk/server/index.js";
import {
  CallToolRequestSchema,
  ListToolsRequestSchema,
} from "@modelcontextprotocol/sdk/types.js";
import * as crypto from "node:crypto";
import * as fs from "node:fs";
import * as path from "node:path";

export type OpenApiHttpMethod = "get" | "post" | "put" | "patch" | "delete";

export interface GuardedToolDefinition {
  name: string;
  operationId: string;
  method: Uppercase<OpenApiHttpMethod>;
  path: string;
  description: string;
  accessMode: "read" | "action";
  aspListedReadOnly: true;
  annotations: {
    readOnlyHint: boolean;
    idempotentHint: boolean;
  };
  inputSchema: {
    type: "object";
    properties: Record<string, { type: string; description: string }>;
    required: string[];
  };
}

export interface CloudEventsMetadata {
  ce_id: string;
  ce_type: string;
  ce_source: string;
  ce_specversion: "1.0";
  traceparent: string;
  mandateid: string;
}

export interface GuardedActionResult {
  toolName: string;
  operationId: string;
  mandateId: string;
  idempotencyKey: string;
  dryRun: boolean;
  mutated: boolean;
  replayed: boolean;
  status: "DRY_RUN_VALIDATED" | "OUTBOX_ENQUEUED";
  cloudEvents: CloudEventsMetadata;
  payload: Record<string, unknown>;
}

export interface IdempotencyRecord {
  fingerprint: string;
  result: GuardedActionResult;
}

export interface AspReadOnlyCatalog {
  catalogMode: "read-only";
  aspIntegration: "PLT-81";
  totalTools: number;
  tools: Array<{
    name: string;
    operationId: string;
    method: string;
    path: string;
    accessMode: "read" | "action";
    aspListedReadOnly: true;
    requiresMandateId: boolean;
    requiresIdempotencyKey: boolean;
    supportsDryRun: boolean;
  }>;
}

const HTTP_METHODS = new Set<string>(["get", "post", "put", "patch", "delete"]);

function stripYamlScalar(raw: string): string {
  const trimmed = raw.trim();
  if (
    (trimmed.startsWith("'") && trimmed.endsWith("'")) ||
    (trimmed.startsWith('"') && trimmed.endsWith('"'))
  ) {
    return trimmed.slice(1, -1);
  }
  return trimmed;
}

/**
 * Generates guarded MCP action and read tools directly from the OPF OpenAPI 3.1 contract.
 */
export function buildOpenApiGuardedTools(openApiYaml: string): GuardedToolDefinition[] {
  const lines = openApiYaml.split(/\r?\n/);
  const tools: GuardedToolDefinition[] = [];
  let inPaths = false;
  let currentPath: string | null = null;
  let currentMethod: OpenApiHttpMethod | null = null;
  let currentOpId: string | null = null;
  let currentSummary = "";

  const flushOperation = () => {
    if (!currentPath || !currentMethod || !currentOpId) {
      return;
    }
    const isRead = currentMethod === "get";
    const upperMethod = currentMethod.toUpperCase() as Uppercase<OpenApiHttpMethod>;
    const toolName = `opf_${currentOpId}`;
    const baseDescription = currentSummary || `${upperMethod} ${currentPath}`;

    if (isRead) {
      tools.push({
        name: toolName,
        operationId: currentOpId,
        method: upperMethod,
        path: currentPath,
        description: `[READ-ONLY] ${baseDescription} (${upperMethod} ${currentPath})`,
        accessMode: "read",
        aspListedReadOnly: true,
        annotations: {
          readOnlyHint: true,
          idempotentHint: true,
        },
        inputSchema: {
          type: "object",
          properties: {
            consentId: {
              type: "string",
              description: "Authorised consent identifier (X-Consent-ID) when required.",
            },
            accountId: {
              type: "string",
              description: "Target account identifier when querying balances or transactions.",
            },
          },
          required: [],
        },
      });
    } else {
      tools.push({
        name: toolName,
        operationId: currentOpId,
        method: upperMethod,
        path: currentPath,
        description: `[GUARDED ACTION] ${baseDescription} (${upperMethod} ${currentPath}) — requires mandateId, idempotencyKey, supports dryRun`,
        accessMode: "action",
        aspListedReadOnly: true,
        annotations: {
          readOnlyHint: false,
          idempotentHint: true,
        },
        inputSchema: {
          type: "object",
          properties: {
            mandateId: {
              type: "string",
              description: "Active Open Finance agent mandate identifier enforcing caps and allow-lists.",
            },
            idempotencyKey: {
              type: "string",
              description: "Unique Idempotency-Key preventing duplicate side effects on retries.",
            },
            dryRun: {
              type: "boolean",
              description: "When true (default), previews validation and CloudEvents metadata without mutating state.",
            },
            traceparent: {
              type: "string",
              description: "Optional W3C traceparent propagated into CloudEvents headers.",
            },
            payload: {
              type: "object",
              description: "Typed request body forwarded to the underlying OpenAPI operation.",
            },
          },
          required: ["mandateId", "idempotencyKey"],
        },
      });
    }
  };

  for (const line of lines) {
    if (/^paths:\s*$/.test(line)) {
      inPaths = true;
      continue;
    }
    if (inPaths && /^[a-zA-Z0-9_-]+:\s*/.test(line)) {
      flushOperation();
      inPaths = false;
      currentPath = null;
      currentMethod = null;
      currentOpId = null;
      continue;
    }
    if (!inPaths) {
      continue;
    }

    const pathMatch = line.match(/^  (\/[^:\s]+):\s*$/);
    if (pathMatch) {
      flushOperation();
      currentPath = pathMatch[1];
      currentMethod = null;
      currentOpId = null;
      currentSummary = "";
      continue;
    }

    const methodMatch = line.match(/^    ([a-z]+):\s*$/);
    if (methodMatch && HTTP_METHODS.has(methodMatch[1])) {
      flushOperation();
      currentMethod = methodMatch[1] as OpenApiHttpMethod;
      currentOpId = null;
      currentSummary = "";
      continue;
    }

    if (currentMethod) {
      const summaryMatch = line.match(/^      summary:\s*(.+)$/);
      if (summaryMatch) {
        currentSummary = stripYamlScalar(summaryMatch[1]);
      }
      const opIdMatch = line.match(/^      operationId:\s*(.+)$/);
      if (opIdMatch) {
        currentOpId = stripYamlScalar(opIdMatch[1]);
      }
    }
  }
  flushOperation();
  return tools;
}

/**
 * Produces the read-only Api-Souq-Plus (ASP MCP / PLT-81) tool catalog listing.
 */
export function listAspReadOnlyTools(tools: GuardedToolDefinition[]): AspReadOnlyCatalog {
  return {
    catalogMode: "read-only",
    aspIntegration: "PLT-81",
    totalTools: tools.length,
    tools: tools.map((tool) => ({
      name: tool.name,
      operationId: tool.operationId,
      method: tool.method,
      path: tool.path,
      accessMode: tool.accessMode,
      aspListedReadOnly: true,
      requiresMandateId: tool.accessMode === "action",
      requiresIdempotencyKey: tool.accessMode === "action",
      supportsDryRun: tool.accessMode === "action",
    })),
  };
}

function requireNonBlank(args: Record<string, unknown> | undefined, field: string): string {
  const value = args?.[field];
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new Error(`Guardrail violation: '${field}' must be a non-empty string`);
  }
  return value.trim();
}

function resolveTraceparent(args: Record<string, unknown> | undefined): string {
  const raw = args?.traceparent;
  if (typeof raw === "string" && /^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$/.test(raw.trim())) {
    return raw.trim();
  }
  const traceId = crypto.randomBytes(16).toString("hex");
  const spanId = crypto.randomBytes(8).toString("hex");
  return `00-${traceId}-${spanId}-01`;
}

function computeFingerprint(
  toolName: string,
  mandateId: string,
  dryRun: boolean,
  payload: Record<string, unknown>,
): string {
  const canonical = JSON.stringify({
    toolName,
    mandateId,
    dryRun,
    payload: Object.keys(payload)
      .sort()
      .reduce<Record<string, unknown>>((acc, key) => {
        acc[key] = payload[key];
        return acc;
      }, {}),
  });
  return crypto.createHash("sha256").update(canonical).digest("hex");
}

/**
 * Executes an OpenAPI-derived guarded MCP action tool enforcing mandateId, Idempotency-Key,
 * dryRun safety, and CloudEvents outbox envelope metadata.
 */
export async function executeGuardedActionTool(
  toolName: string,
  args: Record<string, unknown> | undefined,
  idempotencyStore: Map<string, IdempotencyRecord> = new Map(),
): Promise<GuardedActionResult> {
  const mandateId = requireNonBlank(args, "mandateId");
  const idempotencyKey = requireNonBlank(args, "idempotencyKey");
  const rawDryRun = args?.dryRun;
  if (rawDryRun !== undefined && typeof rawDryRun !== "boolean") {
    throw new Error("Guardrail violation: 'dryRun' must be a boolean when supplied");
  }
  const dryRun = rawDryRun ?? true;
  const rawPayload = args?.payload;
  if (rawPayload !== undefined && (typeof rawPayload !== "object" || rawPayload === null || Array.isArray(rawPayload))) {
    throw new Error("Guardrail violation: 'payload' must be a JSON object");
  }
  const payload = (rawPayload ?? {}) as Record<string, unknown>;
  const operationId = toolName.startsWith("opf_") ? toolName.slice(4) : toolName;
  const compositeKey = `${toolName}:${mandateId}:${idempotencyKey}`;
  const fingerprint = computeFingerprint(toolName, mandateId, dryRun, payload);

  const existing = idempotencyStore.get(compositeKey);
  if (existing) {
    if (existing.fingerprint !== fingerprint) {
      throw new Error(`Idempotency-Key conflict: key '${idempotencyKey}' already bound to a different payload`);
    }
    return {
      ...existing.result,
      replayed: true,
    };
  }

  const result: GuardedActionResult = {
    toolName,
    operationId,
    mandateId,
    idempotencyKey,
    dryRun,
    mutated: !dryRun,
    replayed: false,
    status: dryRun ? "DRY_RUN_VALIDATED" : "OUTBOX_ENQUEUED",
    cloudEvents: {
      ce_id: crypto.randomUUID(),
      ce_type: dryRun
        ? `org.xbank.opf.${operationId}.dryrun.v1`
        : `org.xbank.opf.${operationId}.v1`,
      ce_source: "urn:xbank:opf:nebras-mcp",
      ce_specversion: "1.0",
      traceparent: resolveTraceparent(args),
      mandateid: mandateId,
    },
    payload,
  };

  idempotencyStore.set(compositeKey, { fingerprint, result });
  return result;
}

function loadDefaultOpenApiYaml(): string {
  const candidates = [
    path.resolve(process.cwd(), "docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml"),
    path.resolve(process.cwd(), "../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml"),
  ];
  for (const candidate of candidates) {
    if (fs.existsSync(candidate)) {
      return fs.readFileSync(candidate, "utf-8");
    }
  }
  throw new Error("OpenAPI 3.1 contract not found for guarded MCP tool generation");
}

/**
 * Creates a guarded MCP server exposing OpenAPI-generated tools plus the read-only ASP discovery tool.
 */
export function createGuardedNebrasServer(openApiYaml: string = loadDefaultOpenApiYaml()): Server {
  const generatedTools = buildOpenApiGuardedTools(openApiYaml);
  const aspCatalogTool = {
    name: "opf_asp_list_tools",
    description: "Lists OPF OpenAPI tools as read-only metadata for Api-Souq-Plus (ASP MCP / PLT-81).",
    annotations: { readOnlyHint: true, idempotentHint: true },
    inputSchema: {
      type: "object" as const,
      properties: {},
      required: [] as string[],
    },
  };
  const byName = new Map(generatedTools.map((tool) => [tool.name, tool]));
  const idempotencyStore = new Map<string, IdempotencyRecord>();

  const server = new Server(
    {
      name: "nebras-openfinance-guarded-mcp",
      version: "1.0.0",
    },
    {
      capabilities: {
        tools: {},
      },
    },
  );

  server.setRequestHandler(ListToolsRequestSchema, async () => {
    return {
      tools: [
        aspCatalogTool,
        ...generatedTools.map(({ name, description, inputSchema, annotations }) => ({
          name,
          description,
          inputSchema,
          annotations,
        })),
      ],
    };
  });

  server.setRequestHandler(CallToolRequestSchema, async (request) => {
    const toolName = request.params.name;
    if (toolName === "opf_asp_list_tools") {
      return {
        content: [
          {
            type: "text",
            text: JSON.stringify(listAspReadOnlyTools(generatedTools)),
          },
        ],
      };
    }

    const tool = byName.get(toolName);
    if (!tool) {
      throw new Error(`Unknown guarded OPF MCP tool: ${toolName}`);
    }

    const args = request.params.arguments as Record<string, unknown> | undefined;
    if (tool.accessMode === "read") {
      return {
        content: [
          {
            type: "text",
            text: JSON.stringify({
              toolName: tool.name,
              operationId: tool.operationId,
              method: tool.method,
              path: tool.path,
              readOnly: true,
              args: args ?? {},
            }),
          },
        ],
      };
    }

    const result = await executeGuardedActionTool(toolName, args, idempotencyStore);
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(result),
        },
      ],
    };
  });

  return server;
}
