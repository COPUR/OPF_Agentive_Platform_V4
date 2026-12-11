"use client";

import { useState, useEffect } from "react";
import { ChatWidget } from "../components/ChatWidget";
import {
  DEFAULT_PORTAL_MESSAGES,
  connectOpenPortalChat,
  createPortalHandlers,
  type ChatMessage,
  type SocketLike,
} from "../lib/chat-client";

export default function DeveloperPortal() {
  const [isChatOpen, setIsChatOpen] = useState(false);
  const [chatInput, setChatInput] = useState("");
  const [chatMessages, setChatMessages] = useState<ChatMessage[]>(DEFAULT_PORTAL_MESSAGES);
  const [ws, setWs] = useState<SocketLike | null>(null);

  useEffect(
    () =>
      connectOpenPortalChat({
        isChatOpen,
        wsBase: process.env.NEXT_PUBLIC_AGENT_WS_URL || "",
        setSocket: setWs,
        setMessages: setChatMessages,
      }),
    [isChatOpen],
  );

  const handlers = createPortalHandlers({
    isChatOpen,
    chatInput,
    ws,
    setIsChatOpen,
    setChatInput,
    setChatMessages,
  });

  return (
    <main className="min-h-screen relative flex flex-col">
      {/* Navigation */}
      <nav className="glass border-b border-white/5 sticky top-0 z-40">
        <div className="max-w-7xl mx-auto px-6 h-20 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <div className="w-8 h-8 bg-emerald-500 rounded-lg flex items-center justify-center">
              <span className="font-bold text-white tracking-tighter">XB</span>
            </div>
            <span className="text-xl font-semibold tracking-tight text-white">
              OpenFinance Portal
            </span>
          </div>
          <div className="flex items-center gap-6 text-sm font-medium text-slate-300">
            <a href="#" className="hover:text-emerald-400 transition-colors">
              Documentation
            </a>
            <a href="#" className="hover:text-emerald-400 transition-colors">
              API Reference
            </a>
            <a href="#" className="hover:text-emerald-400 transition-colors">
              SDKs
            </a>
            <button className="px-5 py-2.5 rounded-full bg-white text-black hover:bg-emerald-50 transition-colors font-semibold">
              Sign In (TPP)
            </button>
          </div>
        </div>
      </nav>

      {/* Hero Section */}
      <section className="flex-1 flex items-center justify-center py-24 px-6 text-center">
        <div className="max-w-4xl mx-auto flex flex-col items-center gap-8">
          <h1 className="text-5xl md:text-7xl font-bold tracking-tight text-transparent bg-clip-text bg-gradient-to-br from-white to-slate-400 leading-tight">
            Build the Future of <br className="hidden md:block" />
            <span className="text-transparent bg-clip-text bg-gradient-to-r from-emerald-400 to-emerald-600">
              Banking in the UAE
            </span>
          </h1>
          <p className="text-lg md:text-xl text-slate-400 max-w-2xl leading-relaxed">
            Integrate with X-Bank&apos;s CBUAE-compliant OpenFinance APIs. Access robust SDKs, real-time webhooks, and agent-assisted integration support.
          </p>
          <div className="flex items-center gap-4 mt-4">
            <button className="px-8 py-4 rounded-full bg-emerald-500 hover:bg-emerald-400 transition-colors font-semibold text-white shadow-lg shadow-emerald-500/20">
              Get API Keys
            </button>
            <button className="px-8 py-4 rounded-full glass hover:bg-white/10 transition-colors font-semibold text-white">
              Read Docs
            </button>
          </div>
        </div>
      </section>

      <ChatWidget
        isChatOpen={isChatOpen}
        chatInput={chatInput}
        chatMessages={chatMessages}
        onToggle={handlers.toggle}
        onClose={handlers.close}
        onInputChange={handlers.inputChange}
        onSubmit={handlers.submit}
      />
    </main>
  );
}
