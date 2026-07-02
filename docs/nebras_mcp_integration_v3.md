# Nebras MCP Integration Guide

The **Model Context Protocol (MCP)** allows Nebras Open Finance tools to be exposed to AI agents. The current server is a prototype boundary: it exposes tool shapes and local responses while the gateway-backed consent and payment execution paths mature.

## 1. Installation & Build

Ensure you have Node.js (v18+) installed.

```bash
cd opf-nebras-mcp-server
npm install
npm run build
```

## 2. Configuring Claude Desktop

To allow Claude (or any MCP-compliant agent) to use the Open Finance tools, you must register the local server in your Claude Desktop configuration file.

### Location of config:
- **macOS**: `~/Library/Application Support/Claude/claude_desktop_config.json`
- **Windows**: `%APPDATA%\Claude\claude_desktop_config.json`

### Add the Server:
```json
{
  "mcpServers": {
    "nebras-openfinance": {
      "command": "node",
      "args": [
        "/absolute/path/to/opf-nebras-mcp-server/dist/index.js"
      ]
    }
  }
}
```

## 3. Available AI Tools

Once configured, the AI Agent will automatically have access to:
- **`nebras_initiate_consent`**: Generates a consent-flow response shape aligned to the SCA API model.
- **`nebras_execute_salary_batch`**: Maps a payroll intent and currently returns a prototype intent response.
- **`nebras_execute_car_lease`**: Maps a car-lease payment intent and currently returns a prototype intent response.

### Example Prompt to AI
> "We need to run the monthly payroll for Corporate Account CORP_12345. There are 50 employees and the total is 250,000 AED. Please generate the consent link first, and once I approve it, execute the batch."

The AI can handle the sequential orchestration of the MCP tools; production use must bind those tools to the gateway, consent validation, and audit controls shown in the MCP sequence diagram.

## 4. Agent Economics & Temporal Coordination
When MCP tools are integrated with the backend runtime, requests should route through the `FteHarnessCoordinator`.
- **Economics**: Every MCP tool execution consumes token budgets monitored by the `FteCostOptimizer`. If an external LLM attempts to spam or loop over an MCP tool, the system will throw an `InsufficientFteBudgetException`, protecting the backend from runaway costs.
- **State Management**: MCP session history should be treated as memory input and persisted only after sanitizer and trust checks. Durable MemoryBank/Temporal coupling is a target integration point.
