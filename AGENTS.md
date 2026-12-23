# Agent instructions

Read [the engineering guide](docs/engineering-guide.md), [README](README.md), [Introduction](INTRODUCTION.md), and the relevant source/tests before changing company-brain.

- Keep local bootstrap identity, imported GitLab data, and production identity clearly separate.
- Do not include real company content, access tokens, or credentials in docs or fixtures.
- Document integration behavior only when configuration, authorization, code, and tests support it.
- Keep evaluation methodology and dataset provenance explicit.
- Run relevant tests from README/Introduction and `git diff --check`.

Use the [documentation skill](.agents/skills/documentation-maintenance/SKILL.md) and [read-only reviewer](.agents/agents/documentation-reviewer.md) for documentation changes.

## Agents and skills for this code

Read the matching file before you start; Claude Code loads them by itself.

| File | Use for |
|---|---|
| [`brain-backend-modul`](.claude/skills/brain-backend-modul/SKILL.md) | Skill: Backend von company-brain ändern |
| [`brain-prompt-und-drift`](.claude/skills/brain-prompt-und-drift/SKILL.md) | Skill: Prompt, Drift-Prüfung oder KI-Antwort in company-brain ändern |
| [`brain-frontend`](.claude/skills/brain-frontend/SKILL.md) | Skill: Oberfläche von company-brain ändern |
| [`brain-zugriff-beleg-reviewer`](.claude/agents/brain-zugriff-beleg-reviewer.md) | Agent: Prüft company-brain-Änderungen auf Zugriffslücken zwischen Projekten, unbelegte KI-Befunde und Schreibzugriffe am Menschen vorbei |
