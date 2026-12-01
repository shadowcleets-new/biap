# BIAP code style

The house rules for every line of code in this app. They are short on purpose. Machines enforce
the rules marked **[auto]**, and CI fails if one of them is broken. People and Claude follow the
rest.

## 0. The routine for every change

1. **Before:** `python tools/featuremap.py impact <thing you are changing>` shows what else it touches.
2. **Make the change.** Change only what the task needs. Leave nearby working code alone.
3. **After:**
   ```
   ./gradlew spotlessApply                      # formats everything [auto]
   python tools/stylecheck.py --fix             # removes unused imports [auto]
   python tools/deadcode.py                     # nothing new should appear
   ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
   ```
4. Update `docs/feature-map/map.yaml` for any feature, screen, button or data that was added or
   removed, then run `python tools/featuremap.py check`.
5. Add an entry to `CHANGELOG.md`.

CI runs all of these on every push.

## 1. Formatting [auto]

- **ktlint 1.8.0, `android_studio` style, through Spotless.** Do not argue with the formatter.
  Run `./gradlew spotlessApply` and accept what it does.
- Settings live in two places that must match: `.editorconfig` (read by the IDE) and `houseStyle`
  in the root `build.gradle.kts` (read by the build).
- Indent with 4 spaces. Files use LF line endings and end with a newline.
- There is no hard line limit; 120 characters is the target. Break long lines at argument
  boundaries.

## 2. File layout

Every Kotlin file flows top to bottom in this order:

1. **Header**, mandatory over 100 lines **[auto]**:
   ```kotlin
   /**
    * @file NameOfFile.kt
    * @description One sentence: what this file is responsible for.
    *
    * [TABLE OF CONTENTS]
    * 1. Imports
    * 2. ...
    */
   ```
2. `package`
3. Imports
4. Types (data classes, enums, sealed classes)
5. Constants
6. The main export (the screen, the ViewModel, the store)
7. Its private parts, in the order they appear on screen or are called
8. Small pure helpers, last

Fold larger files into `// #region N. Name` … `// #endregion` sections. The table of contents
lists the regions in order. When you add, remove or rename a region, update the table.

**One responsibility per file.** A screen and its ViewModel are two files: `XScreen.kt` and
`XViewModel.kt`. Pieces shared by several screens in one area go in `XPieces.kt` (for example
`AddPieces.kt` or `DetailPieces.kt`).

## 3. Where code lives

| Folder | Holds |
|---|---|
| `data/` | Models, the repository, stores (`*Store.kt`), pure business rules |
| `data/room/` | Database tables, the DAO, migrations |
| `data/company/` | Firestore company sync, membership, audit |
| `ui/<area>/` | Screens, ViewModels and pieces for one area (design, orders, hub, profile, settings, auth, main) |
| `ui/components/` | UI used by more than one area |
| `ui/Permissions.kt` | Role gating: `seesPrices()`, `seesWorkshop()`, `canShare()` and the rest |
| `theme/` | Colours, type, spacing, shapes, motion |
| `reminders/` | Home-screen widgets and notifications |
| `util/` | Small helpers with no UI and no business rules |
| `security/` | App lock, biometrics, crypto |

Business rules stay out of composables. If a rule decides a number, it belongs in `data/` with a
unit test.

## 4. Naming [auto for most]

- Classes, objects and composables use `PascalCase`. Functions and properties use `camelCase`.
- Constants use `UPPER_SNAKE_CASE`: `const val`, or a `private val` holding a fixed value. They
  go in a `companion object` or at the top level, never as instance fields.
- Backing state is `private val _x` with a public `val x` only when both exist. Otherwise drop the
  underscore.
- Name files after their main declaration: `parseSpokenJob` lives in `SpokenJob.kt`.
- Use the business's own words: *design*, *batch*, *karigar*, *order*, *workshop*. Don't
  translate them into generic ones like *product* or *item*.

## 5. Imports [auto]

- Use explicit imports only. Wildcards (`import x.*`) are not allowed.
- Delete unused imports (`tools/stylecheck.py --fix`).
- Ordering is the formatter's job.

## 6. Comments

- Comments explain **why** the code does something, never **what** it does. If code needs a "what"
  comment, rename things until it doesn't.
- Write KDoc (`/** */`) on public declarations whose purpose is not obvious from the name.
- Mark deliberate simplifications `// ponytail: ...` and name the limit and how to raise it.
- Don't leave commented-out code. Git remembers it.
- `TODO` is allowed only with a reason: `// TODO(owner): restore once Drive fallback is retired`.

## 7. Dead code [checked]

- Delete what nothing uses. `python tools/deadcode.py` lists top-level declarations nothing
  references, and private members never used in their own file. It must report 0 before a commit.
- Anything kept on purpose goes in `KEEP` in `tools/deadcode.py`, with a reason.
- Compiler warnings count as bugs waiting to happen: keep the build at 0 new warnings. The two
  known exceptions are the deprecated crop contract in `PhotoCrop.kt`, which the library has not
  yet replaced.

## 8. Kotlin and Compose

- Prefer `val` over `var`. Prefer immutable collections. Use `?:` and early returns over nesting.
- Never use `!!` unless a comment says why the value cannot be null.
- Money is always `Long` paise. Never use `Double` for prices.
- Every composable takes `modifier: Modifier = Modifier` as its first optional parameter.
- State flows down and events flow up. Screens get state from the ViewModel and send callbacks
  back. Composables don't call the repository directly.
- Read locale, colours and sizes through Compose (`LocalConfiguration`, `MaterialTheme`), never
  from global getters inside a composable.
- Every interactive element without visible text gets a `contentDescription`.
- Role gating always goes through `ui/Permissions.kt`. Never compare roles inline in a screen.

## 9. Data and sync

- Every schema change gets a Room migration and a step in `MigrationChainTest`.
- Every Firestore path the app writes must be covered in `firestore.rules`, with a test in
  `firestore-tests/`.
- Company records only settle on server confirmation. Never delete local data because a write was
  refused.

## 10. Tests

- Test business rules (`data/`) with plain JUnit. Tests mirror the source package.
- Test names say what is guaranteed: `` `a refused change keeps the local copy`() ``.
- A bug fix comes with the test that would have caught it.

## 11. Git

- Use a branch per piece of work. Commit messages follow the `type(area): what changed` style,
  for example `fix(orders): ...` or `chore(style): ...`.
- Never commit `local.properties`, keys, `*.p12` or anything under `C:\Users\acer\keys`.
