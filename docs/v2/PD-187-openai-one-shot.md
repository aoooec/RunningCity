# PD-187 synthetic OpenAI one-shot

This check is opt-in and test-only. It does not enable the production coaching
admission selector, scheduler, worker, or database persistence.

## Before the run

1. In the macOS Keychain Access GUI, create a password item named
   `RunningCity-PD187-OpenAI` with account `one-shot`. Paste the temporary API
   key only into the password field.
2. Select an exact OpenAI model that supports strict JSON Schema output. Put
   only the non-secret model identifier in `RUNNINGCITY_OPENAI_MODEL`.
3. Confirm that the planned run is still one paid chat-completion call. Do not
   run a model-list, key-check, preflight, repair, or retry request.

Never put the key in chat, a repository file, a Gradle property, a command-line
argument, shell history, logs, or evidence. The harness reads the fixed Keychain
item directly and does not print it.

## Explicit run

Run only `SyntheticOpenAiOneShotTest` with the system property
`runningcity.openai.one-shot.enabled=true`. Without that property, the test is
disabled. The model identifier may be supplied through the local process
environment because it is not a secret. No key is accepted through arguments or
environment variables.

From `Backend`, replace the placeholder with the separately approved model ID:

```text
RUNNINGCITY_OPENAI_MODEL='<approved-model-id>' bash gradlew test -Drunningcity.openai.one-shot.enabled=true --tests com.runningcity.report.provider.springai.SyntheticOpenAiOneShotTest
```

The command contains no secret. Do not enable shell tracing, add diagnostic HTTP
logging, or redirect Keychain output while running it.

The harness uses connect/read/outer attempt limits of 5/90/100 seconds and a
single-call budget. It emits only a redacted receipt: pass/fail, request schema
and prompt versions, model, token counts, latency, call count, and a stable error
code. Request and response bodies are never written to the receipt.

## Cleanup

After the single run, close the process and delete the temporary Keychain item
in Keychain Access. Test reports may retain the redacted receipt; they must not
contain an Authorization header, API key, prompt body, or provider response
body. A failed run is not repeated without a new explicit user approval.

One live latency observation proves only connectivity, strict structured output,
and domain validation. It is not evidence for production timeout sizing or
p95/p99 latency.
