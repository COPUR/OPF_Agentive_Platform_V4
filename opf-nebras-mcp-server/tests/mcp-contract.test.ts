import { describe, it, afterEach } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import {
  createNebrasServer,
  NEBRAS_TOOLS,
  handleToolCall,
} from "../src/index.js";

describe("Nebras MCP Tool Contracts", () => {
  const closers: Array<() => Promise<void>> = [];

  afterEach(async () => {
    while (closers.length > 0) {
      const close = closers.pop();
      if (close) {
        await close();
      }
    }
  });

  it("publishes complete JSON Schemas matching listed server tools", async () => {
    const server = createNebrasServer();
    const client = new Client({ name: "contract-client", version: "1.0.0" });
    const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();

    await Promise.all([
      server.connect(serverTransport),
      client.connect(clientTransport),
    ]);
    closers.push(async () => {
      await client.close();
      await server.close();
    });

    const listed = await client.listTools();
    assert.equal(listed.tools.length, NEBRAS_TOOLS.length);
    for (const tool of listed.tools) {
      assert.equal(tool.inputSchema.type, "object");
      assert.ok(Array.isArray(tool.inputSchema.required) && tool.inputSchema.required.length > 0);
      for (const reqField of tool.inputSchema.required) {
        assert.ok(
          tool.inputSchema.properties && reqField in tool.inputSchema.properties,
          `missing property schema for required field ${reqField} in ${tool.name}`,
        );
      }
    }
  });

  it("rejects contract violations on required fields and numeric bounds", async () => {
    await assert.rejects(
      () => handleToolCall("nebras_initiate_consent", { scope: "   " }),
      /scope/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_salary_batch", {
          corporateAccountId: "CORP-1",
          totalEmployees: 0,
          totalAmount: 1000,
          consentToken: "tok-1",
        }),
      /totalEmployees/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_salary_batch", {
          corporateAccountId: "CORP-1",
          totalEmployees: 5,
          totalAmount: -10,
          consentToken: "tok-1",
        }),
      /totalAmount/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_car_lease", {
          leaseContractId: "LEASE-1",
          customerAccountId: "CUST-1",
          monthlyInstallment: 0,
          consentToken: "tok-1",
        }),
      /monthlyInstallment/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_salary_batch", {
          corporateAccountId: "",
          totalEmployees: 5,
          totalAmount: 1000,
          consentToken: "tok-1",
        }),
      /corporateAccountId/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_salary_batch", {
          corporateAccountId: "CORP-1",
          totalEmployees: 2.5,
          totalAmount: 1000,
          consentToken: "tok-1",
        }),
      /integer/,
    );
    await assert.rejects(
      () =>
        handleToolCall("nebras_execute_car_lease", {
          leaseContractId: "LEASE-1",
          customerAccountId: "CUST-1",
          monthlyInstallment: 500,
          consentToken: "",
        }),
      /consentToken/,
    );

    const server = createNebrasServer();
    const client = new Client({ name: "contract-neg-client", version: "1.0.0" });
    const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();
    await Promise.all([
      server.connect(serverTransport),
      client.connect(clientTransport),
    ]);
    closers.push(async () => {
      await client.close();
      await server.close();
    });
    await assert.rejects(
      () =>
        client.callTool({
          name: "nebras_initiate_consent",
          arguments: { scope: "" },
        }),
      /scope/,
    );
  });
});
