# Working on the editor

## Requirements

- **JDK 25.** Gradle runs with the Java in `JAVA_HOME`.
- **An installed TripleA.** The editor uses TripleA's engine (map XML model, game parser, unit
  pictures and look) from its jar, `bin/game-headed-*.jar`. Gradle looks in
  `%ProgramFiles%/TripleA` (macOS: `/Applications/TripleA.app/Contents/app`); for another place
  pass `-PtripleaHome=<folder>`, eg the unzipped `game-headed.zip` of a
  [TripleA release](https://github.com/triplea-game/triplea/releases).

## Run, test, package

```bash
./gradlew run       # start the editor
./gradlew test      # the tests
./gradlew appZip    # the program with its own Java, for this system, in build/distributions
./gradlew appSetup  # Windows: its setup, build/setup, and the msi in it, build/installer;
                    # needs the WiX toolset 3 and the .NET SDK
./gradlew distZip   # the zip for every system, needs Java 25
```

The first build points git at `.githooks`: before a commit that touches the sources or the guide,
`pre-commit` runs UserGuideTest, which fails on a tool, view or menu item the user guide does not
name, a tool without its page or picture, or a page without its way back. `SKIP_GUIDE_CHECK=1 git
commit` skips it once.

The setup's window is in `packaging/setup`, C# for the .NET Framework 4.8 that Windows brings.
To look at a change of it without installing anything: `dotnet run -c Release` in
`packaging/setup/preview`, with a folder as its argument, writes a picture of every page, dark
and light.

To try the update from within the editor without a release: install the editor, set the
environment variable `EDDIES_MAP_EDITOR_UPDATE_MSI` to the path of a setup exe or an msi (eg the
Build workflow's) and start the installed editor. It offers to install that file, by the same
steps as a release's.

## Release

The **Release** workflow builds releases: *Actions → Release → Run workflow*, enter the version
(eg `1.2.0`) and, if needed, the TripleA release to build with (default: the newest). It runs the
tests, builds the Windows program, its setup and the msi in it (not signed), the Mac program
(Apple silicon, not signed) and the zip for
every system, and publishes them as release `v<version>`. The README's *Download* links always
point to the newest one.

## Where things are

All code is in `src/main/java/eddies/mapeditor`, the tests in `src/test/java/eddies/mapeditor`.
[AGENTS.md](AGENTS.md) maps every class and explains how the editor works and its rules.
