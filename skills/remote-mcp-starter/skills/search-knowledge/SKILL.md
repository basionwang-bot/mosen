---

name: search-knowledge
description: Query the connected remote knowledge MCP server and answer with grounded source links.
---

1. Call the `knowledge` MCP search tool with focused keywords derived from the user's question.
2. Read matching excerpts in full before synthesizing an answer, and link every cited document.
3. If the MCP endpoint reports unauthorized status, ask the user to sign in under **Integrations** rather than guessing answers.
