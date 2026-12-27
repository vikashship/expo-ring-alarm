# Security

**Please do not open a public issue for a security problem.** [Report it privately](https://github.com/vikashship/expo-ring-alarm/security/advisories/new) with the version, what can go wrong, and how to repeat it.

Fixes go into the newest version. Older versions do not get their own fixes.

## Keep in mind when you use the package

- The Firebase service account key belongs only on your server. Anyone who has it can ring your users' phones.
- The alert is readable on a locked phone, unless you set `private`.
- For [server events](docs/server-events.md), give each phone its own key that can do nothing else.
