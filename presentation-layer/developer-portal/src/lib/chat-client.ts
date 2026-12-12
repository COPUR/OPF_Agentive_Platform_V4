export type ChatMessage = {
  id: string;
  sender: "user" | "agent";
  text: string;
};

export interface SocketLike {
  readonly readyState: number;
  onmessage: ((event: MessageEvent) => unknown) | null;
  send(data: string): void;
  close(): void;
}

export type StateSetter<T> = (value: T | ((prev: T) => T)) => void;

export const DEFAULT_PORTAL_MESSAGES: ChatMessage[] = [
  {
    id: "1",
    sender: "agent",
    text: "Hello! I am the OPF Integration Agent. How can I help you build with the X-Bank API today?",
  },
];

/**
 * Generates a unique message identifier.
 */
export function defaultIdFactory(): string {
  return Date.now().toString();
}

/**
 * Instantiates a browser WebSocket connection.
 */
export function defaultSocketFactory(url: string): SocketLike {
  return new WebSocket(url);
}

/**
 * Parses an incoming agent WebSocket JSON payload into a chat message, or returns null.
 */
export function parseIncomingAgentMessage(
  rawData: string,
  idFactory: () => string = defaultIdFactory,
): ChatMessage | null {
  try {
    const data = JSON.parse(rawData) as { type?: string; message?: string };
    if (data.type === "AGENT_RESPONSE" || data.type === "ERROR") {
      return {
        id: idFactory(),
        sender: "agent",
        text: String(data.message ?? ""),
      };
    }
    return null;
  } catch (err) {
    console.error("Failed to parse message", err);
    return null;
  }
}

export interface SubmitChatParams {
  input: string;
  socket: SocketLike | null;
  openReadyState: number;
  role: string;
  appendMessage: (msg: ChatMessage) => void;
  clearInput: () => void;
  idFactory?: () => string;
}

/**
 * Validates chat input and open socket state, appends the user message, sends payload, and clears input.
 */
export function submitAgentChat(params: SubmitChatParams): boolean {
  const {
    input,
    socket,
    openReadyState,
    role,
    appendMessage,
    clearInput,
    idFactory = defaultIdFactory,
  } = params;

  if (!input.trim() || !socket || socket.readyState !== openReadyState) {
    return false;
  }

  appendMessage({
    id: idFactory(),
    sender: "user",
    text: input,
  });

  socket.send(
    JSON.stringify({
      prompt: input,
      role,
    }),
  );

  clearInput();
  return true;
}

/**
 * Opens an agent WebSocket when a URL is configured and returns a cleanup function.
 */
export function connectAgentWebSocket(
  wsBase: string,
  setSocket: (socket: SocketLike | null) => void,
  onAgentMessage: (message: ChatMessage) => void,
  socketFactory: (url: string) => SocketLike = defaultSocketFactory,
): (() => void) | undefined {
  if (!wsBase) {
    return undefined;
  }

  const socket = socketFactory(wsBase);
  socket.onmessage = (event: MessageEvent) => {
    const msg = parseIncomingAgentMessage(String(event.data));
    if (msg) {
      onAgentMessage(msg);
    }
  };
  setSocket(socket);

  return () => {
    socket.close();
  };
}

/**
 * Connects the portal WebSocket only while the chat drawer is open.
 */
export function connectOpenPortalChat(params: {
  isChatOpen: boolean;
  wsBase: string;
  setSocket: (socket: SocketLike | null) => void;
  setMessages: StateSetter<ChatMessage[]>;
  socketFactory?: (url: string) => SocketLike;
}): (() => void) | undefined {
  const { isChatOpen, wsBase, setSocket, setMessages, socketFactory } = params;
  if (!isChatOpen) {
    return undefined;
  }
  return connectAgentWebSocket(
    wsBase,
    setSocket,
    (msg) => setMessages((prev) => [...prev, msg]),
    socketFactory,
  );
}

/**
 * Builds UI event handlers for the floating developer-portal chat widget.
 */
export function createPortalHandlers(params: {
  isChatOpen: boolean;
  chatInput: string;
  ws: SocketLike | null;
  setIsChatOpen: (open: boolean) => void;
  setChatInput: (value: string) => void;
  setChatMessages: StateSetter<ChatMessage[]>;
  openReadyState?: number;
}) {
  const {
    isChatOpen,
    chatInput,
    ws,
    setIsChatOpen,
    setChatInput,
    setChatMessages,
    openReadyState,
  } = params;

  return {
    toggle: () => setIsChatOpen(!isChatOpen),
    close: () => setIsChatOpen(false),
    inputChange: (event: { target: { value: string } }) => setChatInput(event.target.value),
    submit: (event: { preventDefault(): void }) => {
      event.preventDefault();
      submitAgentChat({
        input: chatInput,
        socket: ws,
        openReadyState: openReadyState ?? WebSocket.OPEN,
        role: "TOPOLOGY_SYNTHESIS",
        appendMessage: (msg) => setChatMessages((prev) => [...prev, msg]),
        clearInput: () => setChatInput(""),
      });
    },
  };
}
