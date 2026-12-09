# GitHub Issues

Use `gh` to track specs and implementation work in `Eternallyer/android-diary`.
Confirm the target with `gh repo view --json nameWithOwner` before creating an issue.

- Publish with `gh issue create --title "<title>" --body-file "<file>"`.
- Read with `gh issue view <number> --json number,title,body,labels,comments`.
- List with `gh issue list`, using `--state` and `--label` as needed.
- Use native sub-issues for parent work and native issue dependencies for blockers. An issue is ready to start when all its blockers are closed.
- Comment with `gh issue comment`. Set labels with `gh issue edit`.
- Record the resolution in a comment before closing an issue.

**PRs as a request surface: no.**

For Wayfinder, use a `wayfinder:map` issue and child issues labelled `wayfinder:<type>`. Find the first open child with no assignee or open blocker. Assign it to yourself when claiming it. When it is resolved, comment with the outcome, close it, and link the outcome from the map.
