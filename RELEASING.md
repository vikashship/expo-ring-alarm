# Releasing

GitHub Actions builds each release from its tag, and npm shows which commit it came from. No npm token is stored anywhere. A release goes live only after the maintainer approves it with two-factor authentication.

## Each release

1. In `CHANGELOG.md`, rename `## Unreleased` to the new version and date, such as `## 0.1.1 (2027-01-15)`. Commit it.
2. Choose the number with the table in [docs/versions.md](docs/versions.md), then:

   ```bash
   npm version patch          # or minor; tests, commits and makes the tag
   git push --follow-tags
   ```

3. Wait for the **Release** workflow. It checks that the tag, `package.json` and changelog agree, runs the tests, sends the package to npm for approval, and drafts the GitHub release.
4. Approve the package on npmjs.com, or with `npm stage list expo-ring-alarm` and `npm stage approve <stage-id>` (npm 11.15 or newer).
5. Publish the draft on the GitHub releases page.

**README missing on npmjs.com?** npm's website [may not show it](https://github.com/npm/cli/issues/9405) for a release that was approved like this, although the package has it. Then publish the next version from your computer: after `npm version patch`, run `npm publish`, and only then `git push --follow-tags`. The workflow sees that it is already on npm and only drafts the GitHub release. Such a version has no signed provenance.

Never reuse a version number. If a release is broken, publish a fix and run `npm deprecate expo-ring-alarm@<version> "Use <fixed version>"`.

## Once, before the second release

npm must know which workflow to trust. On npmjs.com open **expo-ring-alarm > Settings > Trusted publisher**, choose GitHub Actions, and enter:

| Field | Value |
| :--- | :--- |
| Organization or user | `vikashship` |
| Repository | `expo-ring-alarm` |
| Workflow filename | `release.yml` |

Do this on the day of the release: npm drops the setting if nothing is published with it within 2 days. Afterwards, set **Publishing access** to require two-factor authentication and disallow tokens.
