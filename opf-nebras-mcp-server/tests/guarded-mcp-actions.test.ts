import { describe, it, afterEach } from "node:test";
import assert from "node:assert/strict";
import * as fs from "node:fs";
import * as path from "node:path";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import {
  buildOpenApiGuardedTools,
  createGuardedNebrasServer,
  executeGuardedActionTool,
  listAspReadOnlyTools,
  type IdempotencyRecord,
} from "../src/guarded-actions.js";

describe("OPF-35 Guarded MCP Action Tools & ASP Read-Only Catalog", () => {
  const closers: Array<() => Promise<void>> = [];

  afterEach(async () => {
    while (closers.length > 0) {
      const close = closers.pop();
      if (close) {
        await close();
      }
    }
  });

  it("generates guarded action tools from OpenAPI 3.1 contract requiring mandateId, idempotencyKey, and dryRun", () => {
    const specPath = path.resolve(
      process.cwd(),
      "../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml",
    );
    const yamlText = fs.readFileSync(specPath, "utf-8");
    const tools = buildOpenApiGuardedTools(yamlText);

    assert.ok(tools.length >= 6, "Expected OpenAPI action + read tools");
    const actionTools = tools.filter((t) => t.accessMode === "action");
    assert.ok(actionTools.some((t) => t.operationId === "submitVrpBillPayment"));
    assert.ok(actionTools.some((t) => t.operationId === "authorizeConsent"));

    for (const tool of actionTools) {
      assert.ok(tool.inputSchema.required.includes("mandateId"), `${tool.name} missing mandateId`);
      assert.ok(tool.inputSchema.required.includes("idempotencyKey"), `${tool.name} missing idempotencyKey`);
      assert.ok("dryRun" in tool.inputSchema.properties, `${tool.name} missing dryRun property`);
      assert.equal(tool.annotations.readOnlyHint, false);
    }

    const aspCatalog = listAspReadOnlyTools(tools);
    assert.equal(aspCatalog.catalogMode, "read-only");
    assert.ok(aspCatalog.tools.every((entry) => entry.aspListedReadOnly === true));
  });

  it("fails closed without mandateId or idempotencyKey and enforces dryRun + CloudEvents + Idempotency-Key deduplication", async () => {
    const store = new Map<string, IdempotencyRecord>();

    await assert.rejects(
      () =>
        executeGuardedActionTool(
          "opf_submitVrpBillPayment",
          {
            mandateId: "",
            idempotencyKey: "key-1",
            dryRun: true,
            payload: { creditorId: "DEWA", amount: 120, currency: "AED" },
          },
          store,
        ),
      /mandateId/,
    );

    await assert.rejects(
      () =>
        executeGuardedActionTool(
          "opf_submitVrpBillPayment",
          {
            mandateId: "m-agent-1",
            idempotencyKey: "   ",
            dryRun: true,
            payload: { creditorId: "DEWA", amount: 120, currency: "AED" },
          },
          store,
        ),
      /idempotencyKey/,
    );

    const dryRes = await executeGuardedActionTool(
      "opf_submitVrpBillPayment",
      {
        mandateId: "m-agent-1",
        idempotencyKey: "key-2",
        dryRun: true,
        traceparent: "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
        payload: { creditorId: "DEWA", amount: 120, currency: "AED" },
      },
      store,
    );
    assert.equal(dryRes.mutated, false);
    assert.equal(dryRes.dryRun, true);
    assert.equal(dryRes.cloudEvents.mandateid, "m-agent-1");
    assert.ok(dryRes.cloudEvents.ce_id.length > 0);
    assert.match(dryRes.cloudEvents.ce_type, /^org\.xbank\.opf\./);
    assert.equal(dryRes.cloudEvents.traceparent, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

    const liveRes = await executeGuardedActionTool(
      "opf_submitVrpBillPayment",
      {
        mandateId: "m-agent-1",
        idempotencyKey: "key-3",
        dryRun: false,
        payload: { creditorId: "DEWA", amount: 120, currency: "AED" },
      },
      store,
    );
    assert.equal(liveRes.mutated, true);

    const replay = await executeGuardedActionTool(
      "opf_submitVrpBillPayment",
      {
        mandateId: "m-agent-1",
        idempotencyKey: "key-3",
        dryRun: false,
        payload: { creditorId: "DEWA", amount: 120, currency: "AED" },
      },
      store,
    );
    assert.equal(replay.replayed, true);
    assert.equal(replay.cloudEvents.ce_id, liveRes.cloudEvents.ce_id);

    await assert.rejects(
      () =>
        executeGuardedActionTool(
          "opf_submitVrpBillPayment",
          {
            mandateId: "m-agent-1",
            idempotencyKey: "key-3",
            dryRun: false,
            payload: { creditorId: "ETISALAT", amount: 999, currency: "AED" },
          },
          store,
        ),
      /Idempotency-Key conflict/,
    );
    await assert.rejects(
      () =>
        executeGuardedActionTool(
          "opf_submitVrpBillPayment",
          {
            mandateId: "m-agent-1",
            idempotencyKey: "key-4",
            dryRun: "yes",
          },
          store,
        ),
      /dryRun/,
    );

    await assert.rejects(
      () =>
        executeGuardedActionTool(
          "opf_submitVrpBillPayment",
          {
            mandateId: "m-agent-1",
            idempotencyKey: "key-5",
            dryRun: true,
            payload: ["not-an-object"],
          },
          store,
        ),
      /payload/,
    );
  });

  it("exposes guarded OpenAPI tools and read-only ASP discovery via MCP InMemoryTransport", async () => {
    const server = createGuardedNebrasServer();
    const client = new Client({ name: "opf35-client", version: "1.0.0" });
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
    assert.ok(listed.tools.some((t) => t.name === "opf_asp_list_tools"));
    assert.ok(listed.tools.some((t) => t.name === "opf_submitVrpBillPayment"));

    const discovery = await client.callTool({
      name: "opf_asp_list_tools",
      arguments: {},
    });
    const text = (discovery.content as Array<{ type: string; text: string }>)[0]?.text ?? "";
    const parsed = JSON.parse(text);
    assert.equal(parsed.catalogMode, "read-only");
    assert.ok(Array.isArray(parsed.tools) && parsed.tools.length >= 6);

    const readRes = await client.callTool({
      name: "opf_getAispAccounts",
      arguments: { consentId: "c-read-1" },
    });
    const readText = (readRes.content as Array<{ type: string; text: string }>)[0]?.text ?? "";
    assert.equal(JSON.parse(readText).readOnly, true);

    const guardedActionRes = await client.callTool({
      name: "opf_submitVrpBillPayment",
      arguments: {
        mandateId: "m-mcp-1",
        idempotencyKey: "idem-mcp-1",
        dryRun: true,
        payload: { creditorId: "DEWA", amount: 50 },
      },
    });
    const actionText = (guardedActionRes.content as Array<{ type: string; text: string }>)[0]?.text ?? "";
    assert.equal(JSON.parse(actionText).status, "DRY_RUN_VALIDATED");

    await assert.rejects(
      () => client.callTool({ name: "opf_nonexistent", arguments: {} }),
      /Unknown guarded OPF MCP tool/,
    );
  });
});
