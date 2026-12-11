import type React from "react";
import type { HitlMessage } from "../lib/hitl-client.js";

export interface AgentSidebarProps {
  agents: readonly string[];
  activeAgent: string;
  onSelectAgent: (agent: string) => void;
}

/**
 * Renders the selectable list of Agent-FTE personas in the HITL sidebar.
 */
export function AgentSidebar({
  agents,
  activeAgent,
  onSelectAgent,
}: AgentSidebarProps) {
  return (
    <div className="glass-panel rounded-2xl p-6 flex flex-col gap-4">
      <h2 className="text-xl font-semibold mb-4 text-slate-200">
        Active Agent-FTEs
      </h2>
      {agents.map((agent) => (
        <button
          key={agent}
          onClick={() => onSelectAgent(agent)}
          className={`text-left px-4 py-3 rounded-lg transition-all ${
            activeAgent === agent
              ? "bg-blue-600/20 border border-blue-500/50 text-blue-300"
              : "hover:bg-slate-800 text-slate-400"
          }`}
        >
          <div className="flex items-center gap-3">
            <div
              className={`w-2 h-2 rounded-full ${
                activeAgent === agent ? "bg-blue-400 animate-pulse" : "bg-slate-600"
              }`}
            />
            {agent}
          </div>
        </button>
      ))}
    </div>
  );
}

export interface HitlChatPanelProps {
  activeAgent: string;
  connectionStatus: string;
  messages: HitlMessage[];
  isTyping: boolean;
  input: string;
  messagesEndRef: React.RefObject<HTMLDivElement | null>;
  onInputChange: (e: React.ChangeEvent<HTMLInputElement>) => void;
  onSend: (e: React.FormEvent) => void;
}

/**
 * Renders the HITL agent interview transcript, connection indicator, and prompt composer.
 */
export function HitlChatPanel({
  activeAgent,
  connectionStatus,
  messages,
  isTyping,
  input,
  messagesEndRef,
  onInputChange,
  onSend,
}: HitlChatPanelProps) {
  return (
    <div className="glass-panel rounded-2xl md:col-span-3 flex flex-col overflow-hidden glow-border">
      <div className="bg-slate-800/50 px-6 py-4 border-b border-slate-700/50">
        <h3 className="font-medium text-lg">Interviewing: {activeAgent}</h3>
        <p className="text-sm text-slate-400">
          WebSocket connection: {connectionStatus === "Connected" ? "Stable" : connectionStatus}
        </p>
      </div>

      <div className="flex-1 p-6 overflow-y-auto flex flex-col gap-6">
        {messages.map((msg) => (
          <div
            key={msg.id}
            className={`flex ${msg.sender === "user" ? "justify-end" : "justify-start"}`}
          >
            <div
              className={`max-w-[80%] rounded-2xl px-6 py-4 ${
                msg.sender === "user"
                  ? "bg-blue-600 text-white rounded-br-none"
                  : "bg-slate-800 text-slate-200 rounded-bl-none border border-slate-700"
              }`}
            >
              {msg.sender === "agent" && (
                <div className="text-xs font-semibold text-blue-400 mb-2 tracking-wider uppercase">
                  {msg.agentRole}
                </div>
              )}
              <p className="leading-relaxed">{msg.text}</p>
            </div>
          </div>
        ))}
        {isTyping && (
          <div className="flex justify-start">
            <div className="bg-slate-800 border border-slate-700 rounded-2xl rounded-bl-none px-6 py-4 flex gap-2 items-center">
              <div className="w-2 h-2 bg-blue-400 rounded-full animate-bounce" />
              <div className="w-2 h-2 bg-blue-400 rounded-full animate-bounce delay-75" />
              <div className="w-2 h-2 bg-blue-400 rounded-full animate-bounce delay-150" />
            </div>
          </div>
        )}
        <div ref={messagesEndRef} />
      </div>

      <form onSubmit={onSend} className="p-4 bg-slate-800/30 border-t border-slate-700/50">
        <div className="relative">
          <input
            type="text"
            value={input}
            onChange={onInputChange}
            placeholder={`Ask the ${activeAgent} agent...`}
            className="w-full bg-slate-900/50 border border-slate-700 rounded-xl pl-6 pr-16 py-4 focus:outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500 transition-all"
          />
          <button
            type="submit"
            disabled={!input.trim()}
            className="absolute right-2 top-2 bottom-2 aspect-square bg-blue-600 hover:bg-blue-500 disabled:opacity-50 disabled:hover:bg-blue-600 rounded-lg flex items-center justify-center transition-colors"
          >
            <svg
              xmlns="http://www.w3.org/2000/svg"
              viewBox="0 0 24 24"
              fill="currentColor"
              className="w-5 h-5"
            >
              <path d="M3.478 2.404a.75.75 0 0 0-.926.941l2.432 7.905H13.5a.75.75 0 0 1 0 1.5H4.984l-2.432 7.905a.75.75 0 0 0 .926.94 60.519 60.519 0 0 0 18.445-8.986.75.75 0 0 0 0-1.218A60.517 60.517 0 0 0 3.478 2.404Z" />
            </svg>
          </button>
        </div>
      </form>
    </div>
  );
}
