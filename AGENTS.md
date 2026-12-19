# Agent instructions

Read [the engineering guide](docs/engineering-guide.md), [README](README.md), [Introduction](INTRODUCTION.md), and the relevant source/tests before changing company-brain.

- Keep local bootstrap identity, imported GitLab data, and production identity clearly separate.
- Do not include real company content, access tokens, or credentials in docs or fixtures.
- Document integration behavior only when configuration, authorization, code, and tests support it.
- Keep evaluation methodology and dataset provenance explicit.
- Run relevant tests from README/Introduction and `git diff --check`.

Use the [documentation skill](.agents/skills/documentation-maintenance/SKILL.md) and [read-only reviewer](.agents/agents/documentation-reviewer.md) for documentation changes.

