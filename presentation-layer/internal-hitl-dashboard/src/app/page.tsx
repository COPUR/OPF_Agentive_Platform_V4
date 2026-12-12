"use client";

import { useState, useRef, useEffect } from "react";
import { AgentSidebar, HitlChatPanel } from "../components/HitlPanels";
import {
  HITL_AGENTS,
  INITIAL_HITL_MESSAGES,
  connectHitlSocket,
  createHitlHandlers,
  scrollElementToBottom,
  type HitlMessage,
  type HitlSocketLike,
} from "../lib/hitl-client";

export default function HITLDashboard() {
  const [messages, setMessages] = useState<HitlMessage[]>(INITIAL_HITL_MESSAGES);
  const [input, setInput] = useState("");
  const [isTyping, setIsTyping] = useState(false);
  const [activeAgent, setActiveAgent] = useState("Architecture");
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const [ws, setWs] = useState<HitlSocketLike | null>(null);
  const [connectionStatus, setConnectionStatus] = useState("Disconnected");

  useEffect(() => {
    scrollElementToBottom(messagesEndRef.current);
  }, [messages, isTyping]);

  useEffect(
    () =>
      connectHitlSocket({
        wsBase: process.env.NEXT_PUBLIC_AGENT_WS_URL || "",
        activeAgent,
        setConnectionStatus,
        setIsTyping,
        setMessages,
        setSocket: setWs,
      }),
    [activeAgent],
  );

  const handlers = createHitlHandlers({
    input,
    activeAgent,
    ws,
    setInput,
    setActiveAgent,
    setMessages,
  });

  return (
    <main className="min-h-screen p-8 flex flex-col items-center">
      <header className="w-full max-w-6xl mb-8 flex justify-between items-center">
        <div>
          <h1 className="text-4xl font-bold bg-clip-text text-transparent bg-gradient-to-r from-blue-400 to-purple-500">
            X-Bank OPF Command Center
          </h1>
          <p className="text-slate-400 mt-2">
            Internal HITL Dashboard &amp; PRD Interview Interface
          </p>
        </div>
        <div className="flex gap-4">
          <button className="px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-500 transition-colors font-medium">
            Upload PRD (Dropzone)
          </button>
        </div>
      </header>

      <div className="w-full max-w-6xl grid grid-cols-1 md:grid-cols-4 gap-8 flex-1">
        <AgentSidebar
          agents={HITL_AGENTS}
          activeAgent={activeAgent}
          onSelectAgent={handlers.selectAgent}
        />
        <HitlChatPanel
          activeAgent={activeAgent}
          connectionStatus={connectionStatus}
          messages={messages}
          isTyping={isTyping}
          input={input}
          messagesEndRef={messagesEndRef}
          onInputChange={handlers.inputChange}
          onSend={handlers.send}
        />
      </div>
    </main>
  );
}
