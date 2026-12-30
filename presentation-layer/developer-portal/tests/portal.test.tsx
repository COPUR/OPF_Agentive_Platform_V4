import { describe, it } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import DeveloperPortal from "../src/app/page.js";
import { ChatWidget } from "../src/components/ChatWidget.js";
import {
  DEFAULT_PORTAL_MESSAGES,
  connectAgentWebSocket,
  connectOpenPortalChat,
  createPortalHandlers,
  defaultIdFactory,
  defaultSocketFactory,
  parseIncomingAgentMessage,
  submitAgentChat,
  type ChatMessage,
  type SocketLike,
} from "../src/lib/chat-client.js";

const noop = () => undefined;

describe("DeveloperPortal chat client and components", () => {
  it("parses valid AGENT_RESPONSE and ERROR payloads and rejects invalid JSON", () => {
    const generatedId = defaultIdFactory();
    assert.ok(Number(generatedId) > 0);

    const ok = parseIncomingAgentMessage(
      JSON.stringify({ type: "AGENT_RESPONSE", message: "Use FAPI2 PAR." }),
    );
    assert.equal(ok?.sender, "agent");
    assert.equal(ok?.text, "Use FAPI2 PAR.");

    const err = parseIncomingAgentMessage(
      JSON.stringify({ type: "ERROR" }),
      () => "43",
    );
    assert.deepEqual(err, { id: "43", sender: "agent", text: "" });

    assert.equal(
      parseIncomingAgentMessage(JSON.stringify({ type: "PING", message: "ignored" })),
      null,
    );

    const errors: unknown[][] = [];
    const origError = console.error;
    console.error = (...args: unknown[]) => errors.push(args);
    try {
      assert.equal(parseIncomingAgentMessage("{bad-json"), null);
      assert.equal(errors.length, 1);
    } finally {
      console.error = origError;
    }
  });

  it("submits valid chat input and builds portal handlers for toggle, input, submit, close", () => {
    const sent: string[] = [];
    let messages: ChatMessage[] = [...DEFAULT_PORTAL_MESSAGES];
    let chatOpen = false;
    let chatInput = "how do I onboard?";

    const openSocket: SocketLike = {
      readyState: 1,
      send: (payload: string) => sent.push(payload),
      close: noop,
      onmessage: null,
    };

    const handlers = createPortalHandlers({
      isChatOpen: chatOpen,
      chatInput,
      ws: openSocket,
      openReadyState: 1,
      setIsChatOpen: (open: boolean) => {
        chatOpen = open;
      },
      setChatInput: (val: string) => {
        chatInput = val;
      },
      setChatMessages: (updater: ChatMessage[] | ((prev: ChatMessage[]) => ChatMessage[])) => {
        messages = typeof updater === "function" ? updater(messages) : updater;
      },
    });

    handlers.toggle();
    assert.equal(chatOpen, true);
    handlers.close();
    assert.equal(chatOpen, false);

    handlers.inputChange({ target: { value: "updated question" } });
    assert.equal(chatInput, "updated question");

    let prevented = false;
    handlers.submit({
      preventDefault: () => {
        prevented = true;
      },
    });
    assert.equal(prevented, true);
    assert.equal(chatInput, "");
    assert.equal(messages.length, 2);
    assert.equal(messages[1].text, "how do I onboard?");
    assert.deepEqual(JSON.parse(sent[0]), {
      prompt: "how do I onboard?",
      role: "TOPOLOGY_SYNTHESIS",
    });

    assert.equal(
      submitAgentChat({
        input: "   ",
        socket: openSocket,
        openReadyState: 1,
        role: "TOPOLOGY_SYNTHESIS",
        appendMessage: noop,
        clearInput: noop,
      }),
      false,
    );

    assert.equal(
      submitAgentChat({
        input: "hello",
        socket: { ...openSocket, readyState: 3 },
        openReadyState: 1,
        role: "TOPOLOGY_SYNTHESIS",
        appendMessage: noop,
        clearInput: noop,
      }),
      false,
    );
  });

  it("connects WebSocket via default factory or closed state and routes incoming messages", () => {
    let createdUrl = "";
    let closed = false;
    const attached: SocketLike[] = [];
    let messages: ChatMessage[] = [...DEFAULT_PORTAL_MESSAGES];

    class StubWebSocket implements SocketLike {
      static OPEN = 1;
      readyState = 1;
      onmessage: ((event: MessageEvent) => unknown) | null = null;
      sent: string[] = [];
      constructor(url: string) {
        createdUrl = url;
      }
      send(data: string) {
        this.sent.push(data);
      }
      close() {
        closed = true;
      }
    }

    const origWs = globalThis.WebSocket;
    (globalThis as { WebSocket: unknown }).WebSocket = StubWebSocket;
    try {
      const closedCleanup = connectOpenPortalChat({
        isChatOpen: false,
        wsBase: "ws://localhost:18401/ws",
        setSocket: noop,
        setMessages: noop,
      });
      assert.equal(closedCleanup, undefined);

      const emptyUrl = connectAgentWebSocket("", noop, noop);
      assert.equal(emptyUrl, undefined);

      const cleanup = connectOpenPortalChat({
        isChatOpen: true,
        wsBase: "ws://localhost:18401/ws",
        setSocket: (sock: SocketLike | null) => {
          if (sock) attached.push(sock);
        },
        setMessages: (updater: ChatMessage[] | ((prev: ChatMessage[]) => ChatMessage[])) => {
          messages = typeof updater === "function" ? updater(messages) : updater;
        },
        socketFactory: defaultSocketFactory,
      });

      assert.equal(createdUrl, "ws://localhost:18401/ws");
      assert.equal(attached.length, 1);
      attached[0].onmessage?.({
        data: JSON.stringify({ type: "AGENT_RESPONSE", message: "PAR endpoint ready" }),
      } as MessageEvent);
      attached[0].onmessage?.({
        data: JSON.stringify({ type: "HEARTBEAT", message: "ignored" }),
      } as MessageEvent);
      assert.equal(messages.length, 2);
      assert.equal(messages[1].text, "PAR endpoint ready");

      cleanup?.();
      assert.equal(closed, true);
    } finally {
      (globalThis as { WebSocket: unknown }).WebSocket = origWs;
    }
  });

  it("renders DeveloperPortal and open/closed ChatWidget markup", () => {
    noop();
    const portalHtml = renderToStaticMarkup(<DeveloperPortal />);
    assert.match(portalHtml, /OpenFinance Portal/);
    assert.match(portalHtml, /Banking in the UAE/);
    assert.match(portalHtml, /Get API Keys/);
    assert.match(portalHtml, /Read Docs/);

    const closedHtml = renderToStaticMarkup(
      <ChatWidget
        isChatOpen={false}
        chatInput=""
        chatMessages={DEFAULT_PORTAL_MESSAGES}
        onToggle={noop}
        onClose={noop}
        onInputChange={noop}
        onSubmit={noop}
      />,
    );
    assert.doesNotMatch(closedHtml, /Agent-FTE Support/);

    const openHtml = renderToStaticMarkup(
      <ChatWidget
        isChatOpen={true}
        chatInput="draft prompt"
        chatMessages={[
          ...DEFAULT_PORTAL_MESSAGES,
          { id: "2", sender: "user", text: "Need OAuth metadata" },
        ]}
        onToggle={noop}
        onClose={noop}
        onInputChange={noop}
        onSubmit={noop}
      />,
    );
    assert.match(openHtml, /Agent-FTE Support/);
    assert.match(openHtml, /Need OAuth metadata/);
    assert.match(openHtml, /OPF Integration Agent/);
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
