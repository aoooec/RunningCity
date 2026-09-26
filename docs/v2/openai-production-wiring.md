# OpenAI production wiring

The committed backend can use the real OpenAI API for the existing durable
coaching worker. The connection is fail-safe OFF in source control and requires
both runtime switches plus a server-side API key. No API key is stored in this
repository, image, client bundle, or default configuration.

## Runtime contract

Set these values in the deployment environment or its secret manager:

```text
RUNNINGCITY_COACHING_WORKER_ENABLED=true
RUNNINGCITY_OPENAI_ENABLED=true
OPENAI_API_KEY=<deployment secret>
RUNNINGCITY_OPENAI_MODEL=gpt-5.4-mini-2026-03-17
RUNNINGCITY_COACHING_WORKER_PROVIDER_CONCURRENCY=2
```

The first two switches are intentionally independent. If the worker is enabled
without exactly one provider transport, startup fails. If OpenAI is enabled
without a nonblank key or model, startup also fails. Keeping either switch false
creates no real OpenAI transport and makes no provider call.

The key follows the official server-side environment-variable guidance and is
sent by Spring AI as Bearer authentication. It must never be exposed to the
React client or committed in `.env`, YAML, Gradle properties, logs, screenshots,
or evidence. See the official [OpenAI API authentication reference](https://developers.openai.com/api/reference/overview#authentication).

## Preserved guards

- Spring AI remains pinned at `1.1.8`; provider-internal retry remains one
  attempt, while the durable database job owns the existing bounded retry and
  backoff policy.
- Provider concurrency defaults to 2 and remains environment-overridable. The
  executor and its queue remain bounded to the configured concurrency.
- Connect/read/outer attempt/queue/lease defaults remain 5/90/100/5/120 seconds
  and retain their fail-closed ordering validation.
- Strict branch-specific JSON Schema, domain validation, immutable input,
  ownership checks, lease recovery, duplicate-result guards, and sanitized
  provider failures remain unchanged.
- CI and ordinary tests do not enable the two runtime switches and therefore
  perform zero external API calls. Live smoke tests remain separately opt-in.

`.env.example` contains names and safe defaults only. Copying it to a local
`.env` is optional; `.env` files are ignored by Git. Production should inject
`OPENAI_API_KEY` directly from its platform secret store rather than from a
checked-out file.
