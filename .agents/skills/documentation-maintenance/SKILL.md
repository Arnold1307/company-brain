---
name: company-brain-documentation-maintenance
description: Use when documenting company-brain setup, knowledge ingestion, GitLab integration, identity, evaluation, or local demo data.
---

# company-brain documentation maintenance

Read [the engineering guide](../../../docs/engineering-guide.md), README/Introduction, and the affected source, tests, or evaluation procedure.

## Workflow

1. Trace the behavior through backend, frontend, configuration, and tests.
2. Separate local bootstrap behavior from production accounts and imported organizational knowledge.
3. Document GitLab functionality only with evidence for configuration, authorization, and successful flow.
4. Keep evaluation claims reproducible: state the dataset/procedure, and avoid exposing company content or credentials.
5. Align local-demo docs and setup instructions; check links and `git diff --check`, then run relevant tests.

