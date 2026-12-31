# Architect approval on the head SHA (required check)

Nothing merges into the default branch unless the pull request's **current head SHA** carries the architect verdicts
the family policy asks for: `cicd-devsecops` plus at least two BDAT roles (business, data, application, technology);
changes to auth, token, RBAC, secrets, CI or gate files also need `security` or `technology`. A verdict on an older
commit never counts, so every new push needs fresh verdicts.

Give a verdict as a PR review or PR comment containing exactly one line:

```
[<role>] VERDICT: <APPROVE|REQUEST_CHANGES|REJECT> head=<full 40-character head SHA>
```

`<role>`: `business-architect`, `data-architect`, `application-architect`, `technology-architect`,
`security-architect` or `cicd-devsecops`.

The workflow `.github/workflows/architect-approval.yml` calls the shared, tested tool in
`COPUR/fintechbankx-platform-delivery-iac-cicd-templates` (`tools/architect-approval`, docs in
`docs/delivery/architect-approval-on-head.md`). It publishes the commit status `architect-approval-on-head`, which the
branch ruleset requires. On a push to the default branch it also publishes `merged-via-gate`, flagging merges that did
not go through the chief-orchestrator merge gate.

Single-identity limitation: every agent acts as the same GitHub account, and GitHub does not let an author approve their
own pull request, so the ruleset requires a pull request with 0 native approvals and this check reads verdict text
instead. It proves a verdict for the exact head exists; it cannot prove which agent wrote it.
