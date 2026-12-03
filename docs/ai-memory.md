# Assistant memory

Customers control four types of memory from **AI assistant → Memory**. All are on by default.

| Type | What it keeps | How the assistant uses it |
|---|---|---|
| Short-term | The last four customer messages of the current conversation, read from redacted chat history | Context for the intent classifier, so follow-up questions are understood |
| Long-term | Last used account and language | Starting point for account questions in a new conversation |
| Semantic | Facts saved with "Remember that …" / "Yadda saxla ki …" (up to 50) | Recalled by meaning with `AI_EMBED_MODEL`, or by shared words if the model is down |
| Episodic | Topics and date of each conversation | Answers "What did we talk about last time?" |

## Boundaries

- Every row belongs to the validated subject and canonical customer. Staff have no memory.
- Memory never reaches transfer preparation or execution. AccountAgent still checks a remembered account against the accounts the customer owns.
- Assistant replies, balances and document excerpts are never sent to the classifier as memory.
- Facts that look like passwords, PINs, card numbers or account identifiers are refused.
- A type that is off is neither read nor written. Data it saved earlier stays until deleted.
- Clearing memory does not delete chat history. There is no automatic expiry.

## API

All endpoints require a customer token.

| Endpoint | Purpose |
|---|---|
| `GET /api/v1/ai/memory` | Options and everything saved |
| `PUT /api/v1/ai/memory/options` | Set all four options |
| `DELETE /api/v1/ai/memory/facts/{id}` | Delete one fact |
| `DELETE /api/v1/ai/memory` | Delete all saved memory, keep the options |
