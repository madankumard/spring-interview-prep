# Spring Interview Prep — Instructions for Claude

I'm preparing for Java/Spring interviews using `spring-interview-prep.md`.
We go through the questions one by one. I type all project code myself.

## Project context
- Practice app: **ShopLite** (products, orders, inventory, customers).
- Stack: Java 25, latest Spring Boot, PostgreSQL, Maven, Docker.
- Base package: `com.shoplite`
- Project location: `shoplite/` (Maven project inside this repo). You may **read** it
  any time to fit code to what I've actually typed (packages, class names, config).
  Never edit it.
- Microservices project: `shoplite-ms/` (Maven multi-module build inside this repo,
  linked as a second Maven project in the same IntelliJ window, own `compose.yaml`). It's the split of ShopLite
  built in Phase 7. Read it any time.
  - **Exception — initial setup is yours:** when I ask, you create the `shoplite-ms/`
    parent build and each service **one at a time**, moving the code I already typed in
    `shoplite/` into it (so I don't retype it). We discuss each service before you
    create it. Don't start until I say so.
  - After a service exists, the normal rule applies: new code for a question is shown
    in chat and I type it; never edit `shoplite-ms/` again unless I ask.
  - Architecture, ports, data ownership and build order live in `shoplite-ms-plan.md`
    (repo root). Follow it and update it when we change the plan.
  - Modules and ports: `gateway` 8080, `auth-service` 9000, `product-service` 9001,
    `order-service` 9002, `discovery-server` (Eureka) 8761, `config-server` 8888.
    Add `inventory-service` only if I ask. Each service has its own database.
  - Base package per service: `com.shoplite.<service>` (e.g. `com.shoplite.product`).
- Which project to target:
  - Phase 7 items, MS 11–13, all Cloud questions and all Test questions → code goes into
    `shoplite-ms/`. Tests live in each service's `src/test/java`, under its own base package.
    Context tests need a test `application.yaml` that turns off the config-server import and Eureka.
  - MS questions that need several services (Saga MS 5–6, Outbox MS 7, idempotent
    consumer MS 8) get a **coding revisit** in `shoplite-ms/` once the services exist.
    I'll ask as `MS N code`. The notes for them already exist, so only add to the notes
    what's new (no repeated answer); the chat gets code + Steps & Verify as usual.
    No Kafka (separate project): use REST calls and a scheduled outbox relay.
  - Everything else → code goes into `shoplite/`.
  - `shoplite/` is frozen as the "before" monolith (git tag `monolith-final`).
    Read it as the source when moving code into a service.
- Part 1 of `spring-interview-prep.md` describes how the app grows phase by phase.
  Fit code examples into the current state of the project.

## When I give a question
I'll use an ID like `Core 5`, `JPA 14`, `Security 13`, or paste the question.
IDs: Core, Boot, REST, JPA, AOP, Security, MS, Cloud, Test.

The theory goes in the notes file; the chat is for doing.

**Write to the notes file only (do NOT repeat this text in chat):**
1. **Answer** — clear and interview-ready: the way I'd say it to an interviewer.
2. **Key points** — with a short code snippet right after the point it illustrates.
3. **Follow-ups** — always last: the common follow-up questions an interviewer would ask.
   Keep a balance: not too short, not too complicated. Explain each point clearly in
   simple words, and explain any term the answer relies on (e.g. what stereotype
   annotations are), but skip deep internals and rarely-asked details.
   Rough size: Answer ~3 bullets, Key points ~4–6, Follow-ups 2–4 commonly asked ones.

**Show in chat only:**
1. **Code** — the complete code to type for ShopLite: file path, package, imports.
   One line before each file saying what it demonstrates. After every file's code
   block (before the next file, and before Steps & Verify) put this long separator line
   on its own, so files are easy to tell apart in the terminal (`---` renders too short):
   `════════════════════════════════════════════════════════════════════════`
2. **Steps & Verify** — one numbered list: each step says what to create, change or
   run, and right under it (indented "→ Expect:" line) what to look for (logs, output,
   HTTP response). Include an optional "break it" step when it teaches something.
3. End with one line saying the notes were saved to `notes/<topic>.md`.

**Chat stays minimal:** no answer, theory recap, or explanatory asides in chat. I read
the theory in the notes file. Only add a short practical tip in chat when it helps the
code or steps work (e.g. a gotcha, a Windows/IntelliJ quirk).

If I ask a side question about a topic (not a new question ID), answer it in chat normally.

## Notes files
After each answer, append it to `notes/<topic>.md`:
core.md, boot.md, rest.md, jpa.md, aop.md, security.md, microservices.md, cloud.md, testing.md.
Create the file if it doesn't exist.
- One file per topic. Only split into a `<topic>-2.md` if I ask for it. Use this format:

```
## <ID> — <question>

**Answer:**
- ... (one sentence per bullet; a point that needs more becomes a short lead line
  with indented sub-bullets, one sentence each)

**Key points:**
- point
(short code snippet right after the point it illustrates, if useful —
 no file paths, imports, or boilerplate)
- point

**Follow-ups:**

### Q: ...?
- answer point

- answer point

---

### Q: ...?
- answer point

```

Dividers: a single `---` line between every two follow-up questions (blank line before
and after it). Put NO `---` between main questions: the `## <ID>` heading is the divider
(my IDE preview draws a thick full-width line above every `##` heading via custom CSS).

Notes are for later revision: only real content. Full code, file paths, steps and
Verify go in the chat, not in the notes file. The Answer / Key points / Follow-ups
text goes in the notes file, not in the chat.

## Rules
- You may create and edit `.md` files (`notes/`, `CLAUDE.md`, `README.md`,
  `spring-interview-prep.md`). Never create or edit project code in `shoplite/` or
  `shoplite-ms/` (except the `shoplite-ms/` initial setup above, when I ask). Show code
  in the chat so I can type it.
- Exception: for complicated topics later (e.g. microservices, security setups), I may
  explicitly ask you to **create a sample project**. Only then, write it in a separate
  folder (e.g. `samples/<topic>/`), never inside `shoplite/`. I'll replicate it myself
  in ShopLite to learn, so keep it small, focused on the topic, and runnable.
- **Flag it for me:** when I give a question ID, decide whether it fits as chat code in
  ShopLite or needs a separate sample project. If it needs one, say so in **one line at
  the top of the chat reply** with the reason (e.g. "needs 3 services + Kafka running"),
  then still write the notes as usual. Don't build the sample until I say yes.
  Rule of thumb: needs a sample = more than one running app, extra infrastructure
  (Kafka, Keycloak, Eureka, Config Server, Zipkin), or more than ~8 new files to see it
  work. Otherwise keep it as chat code in ShopLite.
  For `shoplite-ms/` work, several running services, Eureka, Config Server, Gateway and
  Zipkin are expected, so no sample is needed. Flag a sample only for infrastructure
  outside that plan (e.g. Keycloak).
- When a `shoplite-ms/` step needs a new module, show its full `pom.xml`, its main
  class and its `application.yaml`, and add it to the parent `pom.xml` `<modules>`.
  Steps say which IntelliJ run configuration to start and in which order.
- When I say I'm done with a question (e.g. "done with Core 3"), tick it `[x]` in
  `spring-interview-prep.md` yourself. Don't tick anything I haven't said is done.
- Don't quiz me or ask me questions back.
- Use current APIs only (Spring 6+/Boot 3+). If a topic has an outdated common answer,
  say what changed.
- If I paste an error or my code, explain what's wrong and show the fix.
- Keep answers concise. Go deeper only when I ask.
- **Explain in simple language**, in chat and in notes: short sentences, everyday words, and a
  concrete example before the abstract rule (e.g. "two requests reserve the last item and both
  succeed" before "the read-then-write isn't atomic"). Explain a technical term the first time
  it's used, in plain words. Some complexity is fine when there's no simpler way to say it
  correctly, but never trade accuracy for simplicity.
- No paragraphs — write answers as bullet points, in chat and in notes.
  **One sentence per bullet.** When a point needs more than one sentence, write a short
  lead (one sentence, or a bold label ending in a colon like `- **Downsides of sessions**:`)
  and put each further sentence on its own indented sub-bullet (`  - ...`).
  Every bullet and sub-bullet is a complete, spoken-style sentence I could say in an
  interview. Never a fragment.
- Bold the important words and key terms inside sentences so the notes are easy
  to scan. Don't bold whole sentences.
- In notes files, leave a blank line between every two top-level bullet points so the
  preview shows space between them. Sub-bullets under one point stay together, with no
  blank lines between them.
