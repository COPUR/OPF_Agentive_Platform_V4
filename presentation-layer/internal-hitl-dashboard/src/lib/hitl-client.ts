export type HitlMessage = {
  id: string;
  sender: "user" | "agent";
  text: string;
  agentRole?: string;
};

export interface HitlSocketLike {
  readonly readyState: number;
  onopen: ((ev: Event) => unknown) | null;
  onmessage: ((event: MessageEvent) => unknown) | null;
  onclose: ((ev: CloseEvent) => unknown) | null;
  send(data: string): void;
  close(): void;
}

export type HitlStateSetter<T> = (value: T | ((prev: T) => T)) => void;

export const HITL_AGENTS = [
  "Autonomous Ingestion",
  "Topology Synthesis",
  "Compliance Validation",
  "Stakeholder Signoff",
  "Architecture",
  "Code Audit Telemetry",
] as const;

export const INITIAL_HITL_MESSAGES: HitlMessage[] = [
  {
    id: "1",
    sender: "agent",
    text: "Welcome to the OPF Command Center. I am the Architecture Agent-FTE. Please upload your PRD or ask me a question about the current sprint requirements.",
    agentRole: "Architecture",
  },
];

/**
 * Generates a unique message identifier.
 */
export function defaultHitlIdFactory(): string {
  return Date.now().toString();
}

/**
 * Creates a browser WebSocket client for the HITL dashboard.
 */
export function defaultHitlSocketFactory(url: string): HitlSocketLike {
  return new WebSocket(url);
}

/**
 * Formats an Agent-FTE display label into the backend enum string.
 */
export function formatAgentRole(agent: string): string {
  return agent.toUpperCase().replace(" ", "_");
}

/**
 * Scrolls the message anchor element smoothly when present.
 */
export function scrollElementToBottom(
  element: { scrollIntoView: (options: ScrollIntoViewOptions) => void } | null,
): void {
  element?.scrollIntoView({ behavior: "smooth" });
}

/**
 * Processes an incoming HITL WebSocket JSON message into typing and transcript state.
 */
export function processHitlFrame(
  rawData: string,
  activeAgent: string,
  setIsTyping: (typing: boolean) => void,
  appendMessage: (message: HitlMessage) => void,
  idFactory: () => string = defaultHitlIdFactory,
): void {
  try {
    const data = JSON.parse(rawData) as {
      type?: string;
      message?: string;
      role?: string;
    };
    if (data.type === "STATUS") {
      setIsTyping(true);
    } else if (data.type === "AGENT_RESPONSE" || data.type === "ERROR") {
      setIsTyping(false);
      appendMessage({
        id: idFactory(),
        sender: "agent",
        text: String(data.message ?? ""),
        agentRole: data.role || activeAgent,
      });
    }
  } catch (err) {
    console.error("Failed to parse message", err);
  }
}

/**
 * Connects to the HITL agent WebSocket and returns a cleanup callback.
 */
export function connectHitlSocket(params: {
  wsBase: string;
  activeAgent: string;
  setConnectionStatus: (status: string) => void;
  setIsTyping: (typing: boolean) => void;
  setMessages: HitlStateSetter<HitlMessage[]>;
  setSocket: (socket: HitlSocketLike | null) => void;
  socketFactory?: (url: string) => HitlSocketLike;
}): (() => void) | undefined {
  const {
    wsBase,
    activeAgent,
    setConnectionStatus,
    setIsTyping,
    setMessages,
    setSocket,
    socketFactory = defaultHitlSocketFactory,
  } = params;

  if (!wsBase) {
    return undefined;
  }

  const socket = socketFactory(wsBase);
  socket.onopen = () => {
    setConnectionStatus("Connected");
    console.log("WebSocket connected");
  };
  socket.onmessage = (event: MessageEvent) => {
    processHitlFrame(
      String(event.data),
      activeAgent,
      setIsTyping,
      (agentMsg) => setMessages((prev) => [...prev, agentMsg]),
    );
  };
  socket.onclose = () => {
    setConnectionStatus("Disconnected");
    console.log("WebSocket disconnected");
  };
  setSocket(socket);

  return () => {
    socket.close();
  };
}

/**
 * Builds interactive handlers for agent selection, prompt input, and WebSocket submission.
 */
export function createHitlHandlers(params: {
  input: string;
  activeAgent: string;
  ws: HitlSocketLike | null;
  setInput: (value: string) => void;
  setActiveAgent: (agent: string) => void;
  setMessages: HitlStateSetter<HitlMessage[]>;
  openReadyState?: number;
}) {
  const {
    input,
    activeAgent,
    ws,
    setInput,
    setActiveAgent,
    setMessages,
    openReadyState,
  } = params;

  return {
    selectAgent: (agent: string) => setActiveAgent(agent),
    inputChange: (event: { target: { value: string } }) => setInput(event.target.value),
    send: (event: { preventDefault(): void }) => {
      event.preventDefault();
      const readyState = openReadyState ?? WebSocket.OPEN;
      if (!input.trim() || !ws || ws.readyState !== readyState) {
        return;
      }
      const userMsg: HitlMessage = {
        id: defaultHitlIdFactory(),
        sender: "user",
        text: input,
      };
      setMessages((prev) => [...prev, userMsg]);
      setInput("");
      ws.send(
        JSON.stringify({
          prompt: input,
          role: formatAgentRole(activeAgent),
        }),
      );
    },
  };
}
