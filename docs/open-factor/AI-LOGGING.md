# Logging a meal with AI

Someone can photograph a plate or write a sentence ("2 rotis, dal and a katori of rice") and get a list of foods to look over and log. It uses their own key from a provider they choose. They can add what a photo cannot show ("the roti is millet"), and copy a packet the app does not know from a photo of its label. Without a key, nothing about the food log changes and no AI request is ever made.

## What happens

1. The person connects a provider in **Settings → Log with AI** or on the food part of the first run, which shows an example plate being read. It is drawn on the phone from the app's own food list; nothing is sent. Connecting is pick, paste, done. The key is tried against the provider's list of models, which costs nothing, and a sensible model is chosen.
2. They press the shutter, choose a photo, or write a meal in the food search and press **Read this meal**. That sends one request.
3. Foods appear one by one as the answer arrives. Nothing is logged. Each can be changed, swapped or removed, and others added.
4. **Log** saves them as ordinary entries, with Undo.

## Saying what a photo cannot show

A note can be added before the shutter is pressed or after the answer: **Add a note**, then "The roti is millet, no ghee". Reading the meal again with a new note is a new request, so it only happens when that is pressed. If it fails, the earlier answer stays.

**Remember for every meal** keeps the note for all later meals. Those notes are listed under **Settings → Log with AI → Notes about your food**, where they can be changed or removed. There can be 12, each up to 160 characters. They are kept with the app's other settings, so a backup has them.

A retry uses the notes currently in Settings and goes to the provider connected now. It does not send a copy of old remembered notes from the draft.

Providers, keys and models are not named while a meal is read, logged or retried. Who receives photos and words, and who charges for it, is said before a key is pasted. **Settings → Log with AI** shows who is connected.

A note tells the model which food it is looking at. It cannot add a food that is not in the photo, and it never changes the app's own numbers for a food.

### What they wrote comes first

The app does not rely on the answer to remember the note. It reads the note itself, on the phone, and holds every food of the answer against it ([`MealRemarks.kt`](../../openfactor/core/src/main/kotlin/org/openfactor/app/features/assist/MealRemarks.kt)):

- **A kind.** "Not normal roti, jowar atta wali roti" is only matched by a food that goes by those words. The everyday roti does not stand in for it. A food that was ruled out is not used and not offered.
- **A weight.** "Each roti is about 20 g" makes two of them 40 g, in place of the app's usual size. A range is taken in the middle. "2 rotis of 20 g" can mean each or together, so it says *Not sure*. "My rotis are 20 g" is read the way that comes nearest to what the photo showed, and is marked unless that is clear. A weight nearly twice what the photo showed, or half of it, is always marked, and one much further off is not used: it may be of the pot, the packet or the dry grain. What went into a dish ("5 g ghee", "30 g protein"), what was left on the plate and what was weighed before cooking are not what the dish weighs.
- **A word no food here has.** When the answer kept the word as well, or the person set it against another kind ("not normal chilla, zorbo chilla"), the food waits under the person's own words as **Choose the food**, with the nearest foods and, when the model gave numbers, an AI estimate that carries those words. The app does not decide what the word means. Otherwise it may be any everyday word, so the food stays as it was answered and says *Not sure*.
- **A maker's flour the app does know.** For a food made of one flour, the app's own recipe is worked out again with that flour. It keeps their words as its name, says whose flour was used, and says *Not sure*, because nobody measured it.
- **Foods without commas.** "Idli sambar chutney" is three foods, not a kind of any of them. "1 jowar roti and 2 wheat rotis" are two kinds: an answer of just "Roti" is left alone and says *Not sure*.
- **This meal before every meal.** "Not millet today" is stronger than a remembered "my rotis are millet".

Where the answer went another way than the note, the food says *Not sure* even when it matched well. The model may say which words it followed, but that only counts when those words or numbers are in the note. A food or amount the person set by hand stays when the meal is read again, unless they wrote something new about it.

This looks for kinds and weights in short notes in English, Hindi and Gujarati, in either script or mixed. It is not a general reader: what it does not understand it leaves to the model, and the list is still looked over before anything is logged.

## A packet the app does not know

When a barcode is not in the food list, **Photograph the pack** takes two photos: the front, for the name, and the nutrition table. The front can be skipped. New food then opens with the form filled in and the photo of the table above it, to check line by line. Nothing is saved until **Save**, and from then on the barcode finds it, offline.

The numbers are copied, not judged. Only what is printed is used:

- A line that cannot be read stays blank, never zero.
- kJ is turned into calories, and salt into sodium, only when the pack does not print calories or sodium.
- Values are kept in the column they were printed in, per 100 g or per serving.
- If no table was found, the form says so and stays open to type in.

Such a food says where it came from, *Copied from a photo of the pack*. It is the person's own food and is never added to the shipped list.

## Where the numbers come from

The model names foods and judges amounts. The app then looks each name up in its own food list, and uses the list's cited numbers and its own weights for a roti or a katori, unless the person gave a weight. The match has to be good, not merely the best there is.

Only when nothing matches are the model's own numbers used. Such a food says **AI estimate** wherever it is shown, says on its information page that nobody has checked it, and is shared with Health Connect as "(AI estimate)". It is never added to the shipped food list. If the model gave no usable numbers either, the food waits as **Choose the food** and is not counted.

A food the model was unsure of, or that matched loosely, says **Not sure** until someone opens it. Values nobody gave stay missing, never zero.

## What is sent, and to whom

The photo or the sentence, the note with it and the notes kept for every meal go, with the same fixed instructions for everyone, from the phone to the chosen provider over HTTPS. There is no server of ours. History, weight, goals and name are not sent. Each photo is redrawn first, at no more than 1,280 pixels for a meal and 2,000 for the small print of a pack, which leaves its place, time and phone model behind. A pack sends its two photos and no notes.

The answer is treated as untrusted text. Only a list of foods, or the lines of a nutrition table, is read from it, with limits on lengths, amounts and calories; anything else is dropped. Writing in a photo cannot make the app do anything.

## What is kept

| What | Where | Until |
| --- | --- | --- |
| The key | Encrypted with a key held by Android's key store, outside backups, exports and sync | **Remove key**, which deletes both |
| The photo | Memory, and a private file outside backups so a closed app loses nothing | The meal is logged or left, or a day passes |
| The meal being checked | The same place | The same |
| Photos of a pack | Memory only | The food is saved or left, or Android closes the app |
| Notes for every meal | With the app's settings, and in backups | They are removed |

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

The tests show that requests, failures and matching work. They do not show how well a model judges a plate or reads a crumpled label. Amounts from one photo are rough for any model: depth, oil and what lies under the rice cannot be seen.
