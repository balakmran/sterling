# Security policy

## Supported versions

Only the latest minor release gets fixes, in a patch release. If you're on an
older minor, upgrade one minor release at a time with the notes in [Upgrading
Sterling](docs/upgrading.md).

## Reporting a vulnerability

Please report it privately, not in a public issue or pull request. On the
**Security** tab of [balakmran/sterling](https://github.com/balakmran/sterling),
select **Report a vulnerability**.

Include the release you found it in, what it lets someone do, and how to
reproduce it. You'll get a reply as soon as the report can be read, and a fix
and an advisory once the problem is understood.

## What's in scope

- **The Gradle plugin** (`dev.balakmran.sterling`): anything that makes a build
  run code, read files, or send data that it shouldn't.
- **The agent plugin** (`agent-plugins/sterling`): the same kinds of problem in
  its skills and the scripts they run. The scan in the `fix-cves` skill
  downloads one file, [OSV's](https://osv.dev) public Maven database, and sends
  nothing about the project to OSV.

If the vulnerability is in a tool Sterling configures (google-java-format,
Spotless, Error Prone, NullAway, SpotBugs, or JaCoCo), report it to that tool.
Once the tool ships a fix, a Sterling patch release moves to it.

## Releases

Since 0.3.0, the release workflow adds a build provenance attestation to
Sterling's jars, so you can check that a release was built from this repository.
From 0.13.0, each GitHub release also carries the jars and that attestation, as
`sterling-gradle-plugin-<version>.intoto.jsonl`. To check a jar, from there or
from the Plugin Portal:

```bash
gh attestation verify sterling-gradle-plugin-<version>.jar --repo balakmran/sterling
```

Releases are published from a pull request that the maintainer merges by hand
after the full test matrix passes.
