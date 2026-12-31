# ShopLite — Spring Interview Prep

A hands-on practice project for Java/Spring interviews.
Every feature here exists to answer an interview question in `spring-interview-prep.md`.

## Repo layout
```
├── CLAUDE.md                  # How Claude Code helps in this repo
├── spring-interview-prep.md   # Question bank + roadmap (tick as you go)
├── notes/                     # Revision notes, written by Claude per question
│   └── pdf/                   # Dark-theme PDF exports of the notes
├── tools/md2pdf.py            # Regenerates notes/pdf from notes/*.md
└── shoplite/                  # The Spring Boot app (you type this code)
```

## Setup
1. Install Java 25, IntelliJ IDEA, Docker Desktop, Git.
2. Generate the app at https://start.spring.io
   - Maven, Java 25, latest stable Spring Boot (4.1.x)
   - Group `com.shoplite`, Artifact `shoplite`
   - Dependencies: Spring Web, Spring Data JPA, Validation, PostgreSQL Driver,
     Spring Boot Actuator, Testcontainers, Lombok (optional)
3. Unzip it into the `shoplite/` folder and open the repo in IntelliJ.
4. Open IntelliJ's terminal at the repo root and run `claude`.

## Daily workflow
1. Ask Claude Code the next question by ID, e.g. `Core 1`.
2. Read the answer; it's also saved to `notes/`.
3. Type the code into `shoplite/`, run it, check it works.
4. Tick the question in `spring-interview-prep.md` and commit.

## Regenerating the PDFs
The PDFs in `notes/pdf/` don't update on their own when the notes change. Rebuild them after editing `notes/*.md`.

1. One-time setup: Python 3, Google Chrome (standard install path), and the Markdown renderer:
   ```
   pip install markdown-it-py pygments
   ```
2. From the repo root, rebuild what you need:
   ```
   python tools/md2pdf.py                    # every notes/*.md -> notes/pdf/<name>.pdf (dark)
   python tools/md2pdf.py notes/aop.md       # just one file
   python tools/md2pdf.py --theme light      # light version -> notes/pdf/<name>-light.pdf
   ```
3. Commit the updated PDFs together with the notes change.

## What I learned
Log bugs you hit and fixed — great interview stories.

| Date | Topic | What happened / what I learned |
|------|-------|--------------------------------|
|      |       |                                |
