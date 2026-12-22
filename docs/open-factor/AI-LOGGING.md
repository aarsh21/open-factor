# Logging a meal with AI

Someone can photograph a plate or write a sentence ("2 rotis, dal and a katori of rice") and get a list of foods to look over and log. It uses their own key from a provider they choose. Without a key, nothing about the food log changes and no AI request is ever made.

## What happens

1. The person connects a provider in **Settings → Log with AI** or on the food part of the first run: pick, paste, done. The key is tried against the provider's list of models, which costs nothing, and a sensible model is chosen.
2. They press the shutter, choose a photo, or write a meal in the food search and press **Read this meal**. That sends one request.
3. Foods appear one by one as the answer arrives. Nothing is logged. Each can be changed, swapped or removed, and others added.
4. **Log** saves them as ordinary entries, with Undo.

## Where the numbers come from

The model names foods and judges amounts. The app then looks each name up in its own food list, and uses the list's cited numbers and its own weights for a roti or a katori. The match has to be good, not merely the best there is.

Only when nothing matches are the model's own numbers used. Such a food says **AI estimate** wherever it is shown, names the provider on its information page, and is shared with Health Connect as "(AI estimate)". It is never added to the shipped food list. If the model gave no usable numbers either, the food waits as **Choose the food** and is not counted.

A food the model was unsure of, or that matched loosely, says **Not sure** until someone opens it. Values nobody gave stay missing, never zero.

## What is sent, and to whom

The photo or the sentence, with the same fixed instructions for everyone, goes from the phone to the chosen provider over HTTPS. There is no server of ours. History, weight, goals and name are not sent. The photo is redrawn at no more than 1,280 pixels, which leaves its place, time and phone model behind.

The answer is treated as untrusted text. Only a list of foods is read from it, with limits on lengths, amounts and calories; anything else is dropped. Writing in a photo cannot make the app do anything.

## What is kept

| What | Where | Until |
| --- | --- | --- |
| The key | Encrypted with a key held by Android's key store, outside backups, exports and sync | **Remove key**, which deletes both |
| The photo | Memory, and a private file outside backups so a closed app loses nothing | The meal is logged or left, or a day passes |
| The meal being checked | The same place | The same |

A backup restored on another phone does not have the key. If the key store loses its half, the app says the key is needed again.

## When something goes wrong

Every failure keeps the photo or the words, says what can be done, and leaves search one touch away. A request is never repeated by itself: not after an error, and not after Android closed the app. **Try again** is a new request and may be charged. If an answer breaks off, the foods that did arrive stay, marked as possibly incomplete.

## Providers

Checked against each provider's documentation on 22 December 2026. Lists of models are read live. Where a list says which models read photos, that is used; where it does not, only models documented to do so are offered.

| Provider | Asked in | Models that read photos are known from |
| --- | --- | --- |
| OpenAI | Responses | Names in its documentation |
| Claude (Anthropic) | Messages | Its list |
| Gemini (Google) | Generate content | Names in its documentation |
| OpenRouter | Chat completions | Its list |
| OpenCode Go and OpenCode | Chat completions | Its list |
| Grok (xAI) | Responses | Its list |
| Mistral | Chat completions | Its list |
| DeepSeek | Chat completions | Names in its documentation |
| Groq | Chat completions | Names in its documentation |
| Together | Chat completions | Names in its documentation |
| Fireworks | Chat completions | Its list, and names in its documentation |
| Other server | Chat completions | The person, who types its HTTPS address |

OpenCode describes Go as a plan for coding agents. The app says so before a key is pasted.

Not included: services that need more than one pasted key, such as Amazon Bedrock and Google Vertex AI, and ChatGPT or Claude subscriptions, which are not API keys. Servers without HTTPS are refused, because the key would travel in the open.

## Adding or changing a provider

`AiProvider.kt` is the table, `AiRequest.kt` builds the four request formats, `AiStream.kt` reads the four kinds of answer and `AiModels.kt` decides which models are offered. They are plain Kotlin with JVM tests. `AiClientTest` asks every provider in the table over real HTTPS, answered by `FakeProvider` inside the test app. No test needs a key or a network, and none may.

## What has not been measured

The tests show that requests, failures and matching work. They do not show how well a model judges a plate. Amounts from one photo are rough for any model: depth, oil and what lies under the rice cannot be seen.
