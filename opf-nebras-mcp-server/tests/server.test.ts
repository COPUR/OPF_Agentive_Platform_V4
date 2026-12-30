import { describe, it, afterEach } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import {
  createNebrasServer,
  handleFatalError,
  main,
  NEBRAS_TOOLS,
  handleToolCall,
} from "../src/index.js";

describe("Nebras Open Finance MCP Server", () => {
  const closers: Array<() => Promise<void>> = [];

  afterEach(async () => {
    while (closers.length > 0) {
      const close = closers.pop();
      if (close) {
        await close();
      }
    }
  });

  it("exposes all three expected MCP tools over InMemoryTransport", async () => {
    const server = createNebrasServer();
    const client = new Client({ name: "test-client", version: "1.0.0" });
    const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();

    await Promise.all([
      server.connect(serverTransport),
      client.connect(clientTransport),
    ]);
    closers.push(async () => {
      await client.close();
      await server.close();
    });

    const result = await client.listTools();
    assert.deepEqual(
      result.tools.map((t) => t.name),
      [
        "nebras_initiate_consent",
        "nebras_execute_salary_batch",
        "nebras_execute_car_lease",
      ],
    );
    assert.equal(NEBRAS_TOOLS.length, 3);
  });

  it("generates consent redirect URL via nebras_initiate_consent", async () => {
    const server = createNebrasServer();
    const client = new Client({ name: "test-client", version: "1.0.0" });
    const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();

    await Promise.all([
      server.connect(serverTransport),
      client.connect(clientTransport),
    ]);
    closers.push(async () => {
      await client.close();
      await server.close();
    });

    const res = await client.callTool({
      name: "nebras_initiate_consent",
      arguments: { scope: "DOMESTIC_PAYMENT" },
    });
    const text = (res.content as Array<{ type: string; text: string }>)[0]?.text ?? "";
    assert.match(text, /Success: Generated Consent URL\./);
    assert.match(text, /https:\/\/auth\.opf\.xbank\.com\/consent\?id=[0-9a-f-]+&scope=DOMESTIC_PAYMENT/);
  });

  it("submits salary batch and car lease intents with encrypted payload details", async () => {
    const salaryRes = await handleToolCall("nebras_execute_salary_batch", {
      corporateAccountId: "CORP-001",
      totalEmployees: 42,
      totalAmount: 150000,
      consentToken: "tok-123",
    });
    const salaryText = salaryRes.content[0].text;
    assert.match(salaryText, /Success: Salary Batch submitted\./);
    assert.match(salaryText, /INTENT_[0-9a-f]{8}/);
    assert.match(salaryText, /"sourceAccount":"CORP-001"/);
    assert.match(salaryText, /"amount":150000/);

    const leaseRes = await handleToolCall("nebras_execute_car_lease", {
      leaseContractId: "LEASE-77",
      customerAccountId: "CUST-99",
      monthlyInstallment: 2450,
      consentToken: "tok-456",
    });
    const leaseText = leaseRes.content[0].text;
    assert.match(leaseText, /Success: Car Lease Payment submitted\./);
    assert.match(leaseText, /INTENT_[0-9a-f]{8}/);
  });

  it("throws on unknown tool names", async () => {
    await assert.rejects(
      () => handleToolCall("nebras_nonexistent", {}),
      /Unknown tool: nebras_nonexistent/,
    );
  });

  it("connects via main() using an explicit transport", async () => {
    const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();
    const server = await main(serverTransport);
    const client = new Client({ name: "main-client", version: "1.0.0" });
    await client.connect(clientTransport);
    closers.push(async () => {
      await client.close();
      await server.close();
    });

    const tools = await client.listTools();
    assert.equal(tools.tools.length, 3);
  });

  it("logs and delegates exit code on fatal startup error", () => {
    const errors: unknown[][] = [];
    const origError = console.error;
    console.error = (...args: unknown[]) => errors.push(args);
    try {
      assert.throws(
        () =>
          handleFatalError(new Error("boom"), (code) => {
            throw new Error(`exit:${code}`);
          }),
        /exit:1/,
      );
      assert.equal(errors.length, 1);
      assert.equal(errors[0][0], "Server error:");
    } finally {
      console.error = origError;
    }
  });
});
