# Choosing an AI model

Kateki doesn't need an AI key for local food searches, repeat meals, gram edits, or the Macro Closer. AI is an optional tool for interpreting free-form text, meal photos and nutrition labels, or planning a meal. The selected provider receives the input needed for that request. Check its current privacy and billing terms before sending personal data. For example, Google's [Hydrogen pricing and terms](https://aistudio.google.com/docs/whats-new-gemini-4-hydrogen#pricing) distinguish how it handles inputs on the free and paid tiers.

| Provider in Settings | Main model to start with | Optional split for testing |
| --- | --- | --- |
| Gemini | [`gemini-4-hydrogen`](https://aistudio.google.com/docs/models/gemini-4-hydrogen) | Start with one model. Hydrogen uses low thinking for short text tasks; photos keep its default. To compare a stronger photo model, use [`gemini-4-neon`](https://aistudio.google.com/docs/models/gemini-4-neon) as main and Hydrogen as fast. |
| OpenAI | [`gpt-6-luna`](https://developers.openai.com/api/docs/models/gpt-6-luna) | Start with Luna. For a photo comparison, try [`gpt-6.1-terra`](https://developers.openai.com/api/docs/models/gpt-6.1-terra) as main and Luna as fast. |
| Anthropic | [`claude-opus-5-5`](https://platform.claude.com/docs/en/models/opus-5-5/overview) | [`claude-haiku-5-5`](https://platform.claude.com/docs/en/models/overview) is a lower-cost option for text and matching. |
| OpenRouter | Pick a model your account can use, such as [`openai/gpt-6-luna`](https://openrouter.ai/openai/gpt-6-luna) or [`google/gemini-4-hydrogen`](https://openrouter.ai/google/gemini-4-hydrogen). | Keep the provider prefix. A routed model is not the same privacy or pricing choice as sending a request directly to its maker. |
| Custom OpenAI-compatible | Enter your own model and server. | Use a model with image input if you want to send photos. |

Kateki fills a suggested model only for a newly selected native provider. It does not replace a model or fast-model choice you have already saved. You can change either in **Settings → AI model**. Leave **Fast model** blank to use one model. With a split, the main model still reads photos and creates the first proposal of a plan; the fast model handles text-only diary reads, matching against nutrition records, and any model-assisted portion adjustment. Model-assisted flows use the provider's JSON schema support where available, not provider tools or search.

These are starting points, not a ranking measured on food. The providers document the model IDs, modalities and price tiers; a model's actual accuracy and elapsed time on Kateki depend on the input. [The eval guide](../eval/README.md#comparing-current-models) shows how to compare them on the same meals, including billed thinking tokens where the provider reports them.
