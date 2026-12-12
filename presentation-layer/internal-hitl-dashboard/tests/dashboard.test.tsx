import { describe, it } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import HITLDashboard from "../src/app/page.js";
import { AgentSidebar, HitlChatPanel } from "../src/components/HitlPanels.js";
import {
  HITL_AGENTS,
  INITIAL_HITL_MESSAGES,
  connectHitlSocket,
  createHitlHandlers,
  defaultHitlIdFactory,
  defaultHitlSocketFactory,
  formatAgentRole,
  processHitlFrame,
  scrollElementToBottom,
  type HitlMessage,
  type HitlSocketLike,
} from "../src/lib/hitl-client.js";

const noop = () => undefined;

describe("Internal HITL Dashboard client and components", () => {
  it("processes STATUS, AGENT_RESPONSE, ERROR, invalid JSON frames and role formatting", () => {
    assert.ok(Number(defaultHitlIdFactory()) > 0);
    assert.equal(formatAgentRole("Compliance Validation"), "COMPLIANCE_VALIDATION");

    let typing = false;
    const added: HitlMessage[] = [];

    processHitlFrame(
      JSON.stringify({ type: "STATUS" }),
      "Architecture",
      (v: boolean) => {
        typing = v;
      },
      (m: HitlMessage) => added.push(m),
    );
    assert.equal(typing, true);
    assert.equal(added.length, 0);

    processHitlFrame(
      JSON.stringify({ type: "AGENT_RESPONSE", message: "PRD validated", role: "Compliance" }),
      "Architecture",
      (v: boolean) => {
        typing = v;
      },
      (m: HitlMessage) => added.push(m),
      () => "msg-2",
    );
    assert.equal(typing, false);
    assert.deepEqual(added[0], {
      id: "msg-2",
      sender: "agent",
      text: "PRD validated",
      agentRole: "Compliance",
    });

    processHitlFrame(
      JSON.stringify({ type: "ERROR", message: "Timeout" }),
      "Architecture",
      (v: boolean) => {
        typing = v;
      },
      (m: HitlMessage) => added.push(m),
      () => "msg-3",
    );
    assert.equal(added[1].agentRole, "Architecture");

    processHitlFrame(
      JSON.stringify({ type: "OTHER" }),
      "Architecture",
      noop,
      () => {
        throw new Error("should not append");
      },
    );

    const errors: unknown[][] = [];
    const origError = console.error;
    console.error = (...args: unknown[]) => errors.push(args);
    try {
      processHitlFrame("{broken", "Architecture", noop, noop);
      assert.equal(errors.length, 1);
    } finally {
      console.error = origError;
    }
  });

  it("manages WebSocket lifecycle (open, message, close, cleanup) and scrolling", () => {
    let scrolled: unknown = null;
    scrollElementToBottom(null);
    scrollElementToBottom({
      scrollIntoView: (opts: ScrollIntoViewOptions) => {
        scrolled = opts;
      },
    });
    assert.deepEqual(scrolled, { behavior: "smooth" });

    assert.equal(
      connectHitlSocket({
        wsBase: "",
        activeAgent: "Architecture",
        setConnectionStatus: noop,
        setIsTyping: noop,
        setMessages: noop,
        setSocket: noop,
      }),
      undefined,
    );

    let closed = false;
    let status = "Disconnected";
    let typing = false;
    let msgs: HitlMessage[] = [...INITIAL_HITL_MESSAGES];
    const sockets: HitlSocketLike[] = [];

    class StubSocket implements HitlSocketLike {
      static OPEN = 1;
      readyState = 1;
      onopen: ((ev: Event) => unknown) | null = null;
      onmessage: ((event: MessageEvent) => unknown) | null = null;
      onclose: ((ev: CloseEvent) => unknown) | null = null;
      sent: string[] = [];
      constructor(public url: string) {}
      send(data: string) {
        this.sent.push(data);
      }
      close() {
        closed = true;
      }
    }

    const origWs = globalThis.WebSocket;
    (globalThis as { WebSocket: unknown }).WebSocket = StubSocket;
    try {
      const cleanup = connectHitlSocket({
        wsBase: "ws://localhost:18402/ws",
        activeAgent: "Architecture",
        setConnectionStatus: (s: string) => {
          status = s;
        },
        setIsTyping: (v: boolean) => {
          typing = v;
        },
        setMessages: (
          updater: HitlMessage[] | ((prev: HitlMessage[]) => HitlMessage[]),
        ) => {
          msgs = typeof updater === "function" ? updater(msgs) : updater;
        },
        setSocket: (sock: HitlSocketLike | null) => {
          if (sock) sockets.push(sock);
        },
        socketFactory: defaultHitlSocketFactory,
      });

      assert.equal(sockets.length, 1);
      sockets[0].onopen?.({} as Event);
      assert.equal(status, "Connected");

      sockets[0].onmessage?.({
        data: JSON.stringify({ type: "AGENT_RESPONSE", message: "Topology OK" }),
      } as MessageEvent);
      assert.equal(typing, false);
      assert.equal(msgs.length, 2);
      assert.equal(msgs[1].text, "Topology OK");

      sockets[0].onclose?.({} as CloseEvent);
      assert.equal(status, "Disconnected");

      cleanup?.();
      assert.equal(closed, true);
    } finally {
      (globalThis as { WebSocket: unknown }).WebSocket = origWs;
    }
  });

  it("handles UI send, input change, and agent selection callbacks", () => {
    const sent: string[] = [];
    let messages: HitlMessage[] = [...INITIAL_HITL_MESSAGES];
    let input = "Check consent flow";
    let activeAgent = "Compliance Validation";

    const socket: HitlSocketLike = {
      readyState: 1,
      onopen: null,
      onmessage: null,
      onclose: null,
      send: (d: string) => sent.push(d),
      close: noop,
    };

    const handlers = createHitlHandlers({
      input,
      activeAgent,
      ws: socket,
      openReadyState: 1,
      setInput: (v: string) => {
        input = v;
      },
      setActiveAgent: (a: string) => {
        activeAgent = a;
      },
      setMessages: (
        updater: HitlMessage[] | ((prev: HitlMessage[]) => HitlMessage[]),
      ) => {
        messages = typeof updater === "function" ? updater(messages) : updater;
      },
    });

    handlers.inputChange({ target: { value: "New prompt" } });
    assert.equal(input, "New prompt");

    handlers.selectAgent("Stakeholder Signoff");
    assert.equal(activeAgent, "Stakeholder Signoff");

    let prevented = false;
    handlers.send({
      preventDefault: () => {
        prevented = true;
      },
    });
    assert.equal(prevented, true);
    assert.equal(input, "");
    assert.equal(messages.length, 2);
    assert.deepEqual(JSON.parse(sent[0]), {
      prompt: "Check consent flow",
      role: "COMPLIANCE_VALIDATION",
    });

    const emptyHandlers = createHitlHandlers({
      input: "  ",
      activeAgent: "Architecture",
      ws: { ...socket, readyState: 3 },
      openReadyState: 1,
      setInput: noop,
      setActiveAgent: noop,
      setMessages: noop,
    });
    emptyHandlers.send({ preventDefault: noop });
    assert.equal(sent.length, 1);
  });

  it("renders HITLDashboard, AgentSidebar, and HitlChatPanel with typing and user messages", () => {
    noop();
    const dashboardHtml = renderToStaticMarkup(<HITLDashboard />);
    assert.match(dashboardHtml, /X-Bank OPF Command Center/);
    assert.match(dashboardHtml, /Interviewing: Architecture/);
    assert.match(dashboardHtml, /Active Agent-FTEs/);

    const sidebarHtml = renderToStaticMarkup(
      <AgentSidebar
        agents={HITL_AGENTS}
        activeAgent="Compliance Validation"
        onSelectAgent={noop}
      />,
    );
    assert.match(sidebarHtml, /Compliance Validation/);
    assert.match(sidebarHtml, /Code Audit Telemetry/);

    const panelHtml = renderToStaticMarkup(
      <HitlChatPanel
        activeAgent="Architecture"
        connectionStatus="Connected"
        messages={[
          ...INITIAL_HITL_MESSAGES,
          { id: "2", sender: "user", text: "Review OAuth PAR" },
        ]}
        isTyping={true}
        input=""
        messagesEndRef={{ current: null }}
        onInputChange={noop}
        onSend={noop}
      />,
    );
    assert.match(panelHtml, /Review OAuth PAR/);
    assert.match(panelHtml, /animate-bounce/);
    assert.match(panelHtml, /disabled=""/);
  });

  it("reads WebSocket base from NEXT_PUBLIC_AGENT_WS_URL and provides .env.example without hardcoded hosts", () => {
    const appRoot = path.resolve(process.cwd());
    const envExamplePath = path.join(appRoot, ".env.example");
    assert.equal(fs.existsSync(envExamplePath), true, ".env.example must exist");
    const envExample = fs.readFileSync(envExamplePath, "utf8");
    assert.match(envExample, /^NEXT_PUBLIC_AGENT_WS_URL=/m);
    const pageSrc = fs.readFileSync(path.join(appRoot, "src/app/page.tsx"), "utf8");
    assert.doesNotMatch(pageSrc, /localhost/);
    assert.match(pageSrc, /process\.env\.NEXT_PUBLIC_AGENT_WS_URL/);
  });
});
