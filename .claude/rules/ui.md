---
paths:
  - "app/src/main/java/com/sc/biap/ui/**"
  - "app/src/main/java/com/sc/biap/theme/**"
  - "app/src/main/res/**"
  - "app/src/main/java/com/sc/biap/MainActivity.kt"
  - "app/src/main/java/com/sc/biap/Navigation.kt"
  - "app/src/main/java/com/sc/biap/security/**"
  - "app/src/main/java/com/sc/biap/update/**"
  - "app/src/main/java/com/sc/biap/reminders/*Widget.kt"
---
# BIAP UI checklist
**How to use.** Every agent and sub-agent reads this before touching UI, and puts it in any sub-agent prompt. When done, report: rules checked (by number), any "no" with file:line and why, and what was not verified on a device. Each line is a yes/no check; "yes" passes. New or edited code must pass; fix old breaks in the lines you touch and tick `docs/ui-audit.md`.
Paths are under `app/src/main/java/com/sc/biap/`; line numbers may drift, so search the symbol. Reference screen: `ui/profile/AccessManagementScreen.kt` (**AM**). Where AM itself breaks a rule, the rule wins. A shared component not yet in `ui/components/` is moved there the first time a second screen needs it; never copy it.
Home-screen widgets (`reminders/*Widget.kt`) are Glance, not Compose Material 3: only rules 22, 52-59 and 61 apply to them.
A tag like [S8] points to the URL and date in `.claude/rules/ui-sources.md`, which also records where official guidance overrode an older rule here. Lines without a tag are project choices. Recycle bin, duplicate detection and stock views (R125-R140) are agreed features: their rules are required.

## A. Screen frame
1. Is every pushed screen a `Scaffold` + `LargeFlexibleTopAppBar` with `exitUntilCollapsedScrollBehavior` and `nestedScroll`? (AM:285-299, 321; full-screen editors and crop may use a small `TopAppBar`)
2. Do tab roots use `CatalogueHeader` and nothing hand-built of their own? (`ui/main/CatalogueList.kt:110`; its `CircleAction` and type overrides break rules 19 and 29 today, so fix them inside the component)
3. Is the bar title free of `style`, `letterSpacing` and `uppercase()`? (AM:292)
4. Is there a subtitle only when it carries live information, such as a count, in sentence case? (AM:293-298)
5. Is Back the one shared button: `AuthBackButton` (an `IconButton`, so a 48dp touch target), AutoMirrored ArrowBack, description "Back"? (`ui/auth/AuthPieces.kt:122`; AM:299)
6. Is a top-bar Save one `Button` with `ButtonDefaults.shapes()`, default height and shape? (`ui/profile/ProfileScreen.kt:158`, minus its custom shape)

## B. Spacing and layout
7. Is every padding, gap and spacer an `AtelierSpacing` token (4/8/12/16/24/32)? (`theme/AtelierSpacing.kt:5`)
8. Is the screen edge `Base` (16), the sheet side `Large` (24), and 24 only on sign-in and gate screens? (AM:336-337, 624; `ui/auth/AuthPieces.kt:111`)
9. Are component sizes (avatar, thumbnail, spinner) named constants, not inline dp? (AM `AvatarSize`, `RowSpinnerSize`)
10. Does a list with a FAB clear it with one named bottom-padding constant? (AM:340 has the value, still to be named)
11. Is padding applied after `verticalScroll`, so content never clips at an inset edge? (AM:618-625)

## C. Lists, cards, shapes
12. Are grouped rows (settings, menus, people, buyers, choices, the bin) `SegmentedListItem` with `ListItemDefaults.segmentedShapes` and `SegmentedGap`? (AM:499-522, 640-655) [S8]
13. Is each row container `surfaceContainerHigh` (`Highest` inside a sheet, `secondaryContainer` when selected, `errorContainer` for destructive)? (AM:659, 650, 563)
14. Is the page `surface`, with no card or row coloured `surface` on top of it? (AM:659)
15. Is every corner an `AtelierShapes` token or `CircleShape`, with no `RoundedCornerShape(n.dp)` outside `theme/`? (`theme/Theme.kt:183`)
16. Thumbnails `CornerSmall` (12), panels and photo cards `CornerLarge` (28), medium tiles `CornerMedium` (20)? (`theme/Theme.kt:184-186`)
17. Do all photo-led design rows (catalogue, archived, bin, pickers) come from one shared row component? (`ui/main/CatalogueRow.kt`)

## D. Type
18. Is every emphasis a Material `*Emphasized` token, with no `*Strong` alias, and does `theme/Type.kt` give each used `*Emphasized` style a heavier weight (R96)? [S11]
19. No `fontWeight`, `fontSize` or `letterSpacing` at a call site?
20. Sheet title `headlineSmallEmphasized`; row title `titleMediumEmphasized`; supporting text `bodyMedium` in `onSurfaceVariant`; dialog title default? (AM:534, 649-650)
21. Is there one section header: sentence case, `labelLargeEmphasized`, `primary`, padding start `Base`, top `Large`, bottom `Compact`? (AM:404-413; the numbered `FormSection` in `ui/design/AddPieces.kt:189` only on the new-design form)

## E. Colour and theme
22. Only `MaterialTheme.colorScheme` roles plus `.success` and `.warning`? (`theme/Theme.kt:39-43`; exceptions: Google mark, scrim and text over a photo (through one shared overlay such as `OverlayPill`), PDF and share-card output, Glance uses `GlanceTheme`)
23. Does each foreground use the matching `on...` role of its container, with container roles used only as fills, dividers `outlineVariant`, page `surface` and navigation areas `surfaceContainer`? (AM:270-273) [S12]
24. Checked in light, dark and AMOLED, with grouped surfaces still visible? (`theme/Theme.kt:109-117`; AMOLED is a project theme) [S15]
25. Is text contrast at least 4.5:1 (3:1 for large text and icons)? [S15] [S22]

## F. Buttons and FAB
26. Does every `Button`, `TextButton` and `FilledTonalButton` pass `shapes = ButtonDefaults.shapes()`? (AM:270, 281) [S2]
27. One primary `Button` per screen or sheet (a top-bar Save counts as it); secondary `FilledTonalButton`; minor and dialog actions `TextButton`, except the destructive confirm in rule 38; no `OutlinedButton` (a project choice; Material allows it)? [S2]
28. Is the full-width primary in sheets, gates and sign-in `AuthPrimaryAction` with a busy label, at `ButtonDefaults.MediumContainerHeight` with its matching content padding [S2]? (`ui/auth/AuthPieces.kt:270`; AM:598)
29. No buttons hand-built from `Box`/`Row`/`Text`, and no custom corner shape or fixed height at a call site? Icon actions are `IconButton`/`FilledTonalIconButton`. (`AuthPrimaryAction` sets its own pill shape and 64dp height internally; do not copy that elsewhere. Its fixed `height` still breaks rule 63.) Keeping it differs from [S2].
30. Is the FAB `MediumExtendedFloatingActionButton`, `expanded = atTop`, default shape and colour, sentence-case verb label? (AM:303-317)
31. Does the FAB icon always carry the label as its `contentDescription`? The expanded text is not read out by screen readers (checked on the emulator, 2026-12-24).

## G. Sheets, dialogs, destructive actions
32. Bottom sheet for any picker, list of actions or short one-step form (the Team Access style); `AlertDialog` only for a confirm, one field or a short message; a multi-step or long keyboard form is a full screen? [S23] [S24]
33. Do sheets use the one `Sheet` wrapper: `rememberBottomSheetState` with `enabledValues` Hidden/PartiallyExpanded/Expanded (half height first, then pulled up [S24]), scrolls, `Large` sides, `Base` bottom, `Compact` gap (24 between stacked fields, rule 106)? Add no inset padding: `ModalBottomSheet` already applies the navigation bar and keyboard insets through `contentWindowInsets`. (AM:611-630; its `navigationBarsPadding` is a harmless no-op) [S1] [S24]
34. In a sheet with a long list, does the list take `weight(1f, fill = false)` with the primary button pinned?
35. Does a form stay open, with a spinner, until the save succeeds, with field errors inline and a save or network failure that belongs to no field shown in a basic dialog? [S23] [S25]
36. Dialogs: default title style, shape and container; one confirm and one dismiss; no action menu inside a dialog; no sheet-on-dialog stacking?
37. Does anything that removes a person's access (even if it can be given back), destroys or overwrites saved data, or cannot be undone, ask first: error icon, title "Verb object?", body with the consequence? (AM:255-283) [S22] [S23]
38. Is that confirm an `errorContainer` `Button` repeating the verb, with `TextButton` "Cancel" ("Keep editing" only for discard)? Use `DangerDialog` (`ui/components/AccessDialogs.kt:27`) for it. (AM:269-281)
39. Do reversible changes to the catalogue or a form that do not touch anyone's access (archive, restore, move to bin, remove an attachment from an unsaved form) skip the dialog and show a snackbar with Undo? Exception (owner): removing a size that has stock or a price typed keeps its confirm. [S21] [S22]
40. Does sign out ask for confirmation?

## H. Forms and selection
41. Are labelled fields `AuthField` everywhere (screens, sheets, dialogs)? (`ui/auth/AuthPieces.kt:171`; search uses `CatalogueSearchField`, `ui/main/CatalogueList.kt:168`). `AuthField` today is single-line with no prefix, supporting text or disabled state and a fixed height: add the parameter you need (and `heightIn`) to `AuthField` itself before moving a field to it; do not fork it.
42. Field errors shown with `isError` + `AuthErrorLine` under the form, never loose red text, keeping what was typed? (`ui/auth/AuthPieces.kt:242`)
43. Keyboard type, IME action and input filter set, with a rupee prefix on money? (`ui/components/InputFilters.kt`)
44. Single choice = `SegmentedListItem(selected =, onClick =)`; multi choice = `SegmentedListItem(checked =, onCheckedChange =)` or a whole `toggleable` row, with a trailing checkbox that has `onCheckedChange = null`; on/off = `toggleable(role = Role.Switch)` + `Switch(onCheckedChange = null)`? (AM:640-655; `ui/components/ShareOptionsDialog.kt:83`)
45. Filters are `FilterChip`; actions and suggestions are extra-small buttons, not `AssistChip`/`SuggestionChip`; status is one non-clickable tag (AM:669 `RoleTag`)? No chip used as a primary button. [S26]
46. Is there one component per repeated editor (size/stock/price row, custom size dialog, attributes, karigar picker, design picker, photo source), used by both create and edit?

## I. States and feedback
47. Under 200ms no indicator; 200ms to 5s `ContainedLoadingIndicator` (page, over content) or `LoadingIndicator` (inline, button); over 5s or known progress a progress indicator (`LinearWavyProgressIndicator` by default; circular or flat allowed), one per group, same kind for the same process? [S10]
48. Is loading separate from empty, so "nothing here" never flashes first? [S28]
49. Empty state = shaped badge icon, `titleMediumEmphasized` title, centred `bodyMedium` body, optional action? (AM:704-720) [S28]
50. Does every failed load show a plain sentence and "Try again", never raw exception text or an endless spinner? (AM:365-371)
51. Results, including plain success, are snackbars on the Scaffold; no `Toast`; a dialog only when a decision is needed or a save failed (R35)? (AM:319) [S21] [S23]

## J. Words and formats
52. Sentence case for titles, buttons, labels and menu items; no typed ALL CAPS? [S19]
53. One name per thing: "Inventory" (not Portfolio/catalogue for the tab), "Workshop", "Team access", "Out of stock", "backup passphrase", "code" (not OTP), "karigar" lowercase, "Attributes", "pieces"? The Hindi voice prompts stay (owner).
54. Verbs: "Move to bin" is reversible, "Delete forever" destroys, Remove takes out of a list, Archive/Restore retire and return, Done closes, Try again retries?
55. Is the ellipsis "…" (never "..."), the separator " · ", no period after a lone sentence (label, snackbar, dialog body, supporting text), periods only where there are two or more, no "!"? [S19]
56. Is every shown size `SizeUtils.label(size)`? (`util/SizeUtils.kt:43`)
57. Is all shown money `rupees(paise)`, and is a money field prefilled with the same number without a trailing ".0" (the ₹ is the prefix, rule 43)? (`ui/main/CatalogueRow.kt:439`)
58. Are dates "d MMM yyyy" and times per the phone's 12/24h setting, from one shared formatter? (`ui/main/MainScreen.kt:444` reads the setting)
59. Are price words hidden from roles without `seesPrices()`? (`ui/Permissions.kt:25`)

## K. Touch and accessibility
60. Every touch target at least 48x48dp, including chips, steppers and remove badges? [S15] [S29]
61. Every icon-only control named with action and object ("Remove size XL"); decorative icons `null`? [S29]
62. Do clickable rows declare a role and state (`selectable`/`toggleable`/`Role.Button`), with one focus stop per row? [S29]
63. `heightIn(min =)`, never `height()`, on anything holding text? [S29]
64. Checked at font scale 1.3 and 2.0 and in landscape: nothing clipped, actions reachable by scrolling, button rows wrap (`FlowRow`)?
65. Is nothing told by colour alone, and do section titles carry `semantics { heading() }`? [S22] [S29]

## L. Motion, back, insets, adaptivity
66. Motion specs from `MaterialTheme.motionScheme` (spatial for movement, effects for fade); no hand-tuned `tween`/`spring`? (`theme/Theme.kt:154-172`) [S12]
67. Keyed lists use `animateItem()`, and decorative motion respects `rememberPerformanceProfile()`? (`ui/PerformanceProfile.kt:23`)
68. `BackHandler(enabled = <there is something to intercept>)`, so predictive back previews otherwise? (`ui/design/DesignDetailScreen.kt:431`) [S14]
69. Unsaved input guarded on back by `DiscardChangesDialog`? (`ui/design/AddDesignScreen.kt:1053`) [S15]
70. In-screen steps have a `BackHandler`, and input survives rotation (ViewModel or `rememberSaveable`)? [S15]
71. Edge to edge: bar colour reaches the screen edge, insets come once from Scaffold/sheet, bottom bars and focused fields clear the navigation bar and keyboard (`imePadding`)? (targetSdk 37: no opt-out) [S13]
72. Does it still work on a width of 600dp or more and in any orientation (no fixed widths; `widthIn(max =)`)? Android ignores orientation and resize locks there. [S16]
73. Back and system behaviour checked with gesture navigation and 3-button navigation?

## M. Navigation and system
76. Bottom navigation is `ShortNavigationBar` with 3-5 fixed destinations, 1-2 word labels that never wrap, a filled icon when active; horizontal items at 600-839dp, a navigation rail at 840dp and up? [S7]
77. Does re-tapping the current tab scroll to top, each tab keep its state, and no swipe move between tabs? [S7]
78. One start destination with no Up arrow on it, and Back and Up doing the same thing? [S20]
79. Is each back handler enabled from state with one job (no logic or logging), no `onBackPressed`/`KEYCODE_BACK`, and custom motion on `NavDisplay`'s `predictivePopTransitionSpec`? A cancelled gesture changes nothing. [S14]
80. Nothing tappable or draggable under system gesture insets; text and buttons clear cutouts; system bar icons contrast with what is behind them? [S13] [S14]
81. `enableEdgeToEdge()`, `adjustResize` and no edge-to-edge or predictive-back opt-out kept? [S13] [S14]
82. Layout picked by window width class (`currentWindowAdaptiveInfoV2()`), never a tablet check, and usable at compact height (under 480dp)? [S16]
83. Rotation, fold and split screen keep scroll, typed text and keyboard; external keyboard, mouse and stylus work? [S16]
84. System splash through `core-splashscreen`, light and dark window background, no second splash screen or startup spinner? [S17]
85. Is each permission asked when the feature is used, never at startup, with the reason given and the app still usable if refused? Notifications use one channel per purpose, never advertise, and check `areNotificationsEnabled()` before sending. [S15] [S17]
86. Photos picked with the system photo picker; haptics only action-based `HapticFeedbackConstants`, used sparingly? [S17]
87. Do password fields follow the phone's show-password settings (`TextObfuscationMode.System`)? [S18]

## N. Components and theme
88. Single or multi-select of views or sort order uses a connected button group on one line, never segmented buttons? [S3]
89. No navigation drawer, bottom app bar, small or surface-colour FAB, or non-flexible medium/large app bar; a FAB menu opens only from a plain FAB with 2-6 labelled actions; an app bar carries at most 2 actions? [S4] [S5] [S6] [S7]
90. New menus use the expressive vertical menu? [S9]
91. Button labels 1-3 words where possible, at most one leading icon, readable within two lines at 200% text? [S2]
92. Button and icon-button sizes and padding come from `ButtonDefaults`/`IconButtonDefaults`, not literals? [S2]
93. Toggle icons outlined when off, filled when on? [S2]
94. Rows: thumbnail leading (square for products, round only for people), same positions on every row, at most 3 trailing actions (tappable ones are `IconButton`), one selection control? [S8]
95. No alpha or deprecated Material API (`rememberModalBottomSheetState`, `LocalMotionScheme`, stateless `Slider`, `confirmValueChange`); experimental ones (`LoadingIndicator`, `MaterialShapes`) opted in? [S1] [S27]
96. Does `theme/Type.kt` pass `*Emphasized` styles explicitly? Passing only baseline styles makes emphasis look like body text in material3 1.5.0 (not checked on a device). [S11]
97. At most two "hero" moments in the whole app, and nested corner radius = outer radius minus padding? [S12]

## O. UX
98. Address the user as "you", never mixing "my" and "your"; words spelled out (no "e.g.", "etc."); no ellipsis on a button that opens something (busy labels may)? [S19]
99. Does risky-action text say plainly what happens and how to get it back, with a specific question as title, never "Are you sure?" or "Warning"? [S19] [S23]
100. Basic dialog: at most two buttons, confirm trailing, dismiss never disabled? [S23]
101. Sheets close by scrim, swipe and Back, keep the drag handle, and show a close button if full screen? [S24]
102. Snackbar: at most 2 lines and one action, above the FAB and navigation bar, never the only way to reach a function? [S21]
103. A snackbar with Undo uses `SnackbarDuration.Indefinite` and handles both results? [S21]
104. Stored data is only deleted or changed in a way that is reversible, checked before saving, or confirmed? [S22]
105. Every field has an always-visible label that does not wrap or truncate, marks "required", and shows units as prefix or suffix? [S25]
106. At least `Large` (24) between two stacked fields, one field style per form, no more than 3 connected fields? [S25]
107. Field errors all shown at once, each with an icon and how to fix it? [S25] [S22]
108. Keyboard action is Next between fields and Done on the last; nothing already entered is typed again? [S25] [S22]
109. Full-screen forms: confirm names the result ("Save", "Create"), stays enabled, and leaving with changes asks to discard? [S23]
110. Search says what it searches, keeps the query visible over results, and Back clears it and restores the list? [S26]
111. Filter labels are nouns of 20 characters or fewer, one selection model per screen? [S26]
112. Empty states say why and offer the next step; "no data", "sign in needed" and "failed" look different? [S28]
113. Saved data shows at once from the phone; edits save locally first and sync later; online-only actions say when you are offline? [S28]
114. Do typed input, open menus and running actions survive screen lock, app switching and rotation? [S15]

## P. Accessibility
115. Control outlines, selected and toggle states, status icons and button containers at least 3:1 against what is next to them (a lone FAB and disabled items excepted)? [S22] [S30]
116. Adjacent targets about 8dp apart; a small drawn control takes `minimumInteractiveComponentSize()` before any size modifier? [S29] [S30]
117. Usable at 200% text: sizes and line heights in sp, no heights that assume text size? [S22] [S29]
118. Descriptions state purpose, without the role word, unique per list item; photo descriptions name the design, 140 characters or fewer, no "image of"? [S29] [S30]
119. Is each design card or row one TalkBack stop (`mergeDescendants`), with decoration hidden? [S29]
120. Every swipe, drag or long-press also reachable by a tap and exposed as a custom action or `onLongClickLabel`? [S22] [S29]
121. Do save, sync and error messages use `liveRegion` (Polite) and field errors `error()` semantics; no `announceForAccessibility`? [S22] [S29]
122. Custom sheets set `paneTitle`, custom progress sets progress semantics, and TalkBack order matches the screen? [S29]
123. With animations off, do looping or custom animations stop; nothing moving over 5s without a pause, nothing flashing over 3 times a second? [S22] [S29]
124. UI tests call `enableAccessibilityChecks()`, and changed screens are tried with TalkBack and Accessibility Scanner (report if not done)? [S29]

## Q. Recycle bin (required)
125. Does deleting a design mean "Move to bin": no dialog, snackbar "Moved to bin" with Undo? [S21] [S22]
126. Is there one Bin screen using the shared design row, showing days left, a "Restore" per row and its own empty state?
127. Does the Bin screen say designs are deleted forever after 30 days, and does the app purge them 30 days after deletion? (project choice; [S23] [S28])
128. Do "Delete forever" and "Empty bin" confirm as in R37-R38, naming what is lost?
129. Are binned designs absent from stock views, search, export, buyers, order and job pickers and counts?
130. Does Restore bring back photos, stock and prices, to the view it was in (archived stays archived)?
131. Is bin state synced, so another phone cannot bring a design back or lose a restore?

## R. Duplicate-design detection (required)
132. Before a new design is saved, are its name (trimmed, any case) and photos checked against all designs, archived and binned included, on the phone and offline?
133. Is a match shown in a sheet with thumbnail, name and where it is (in stock, out of stock, archived, bin), prices hidden per R59?
134. Are the choices "Open existing" and "Save anyway" (plus "Restore" for a binned match), with typed input kept?
135. Does it only warn: never block, merge or delete on its own?

## S. Stock views (required)
136. Does Inventory have separate "In stock", "Out of stock" and "Archived" views, chosen with one single-select connected button group (R88) showing counts? [S3]
137. Is every design not in the bin in exactly one view ("Out of stock" = no pieces in any size and not archived)?
138. Does the chosen view survive rotation and Back, with search working inside it and saying so?
139. Does each view have its own empty state, and does a change that moves a design out say where it went?
140. Is each state told by words, not colour alone? [S22]

## Before you report done
74. No new `RoundedCornerShape(`, raw spacing dp, `*Strong`, `fontWeight =`, `letterSpacing =`, `Toast`, `"..."` or `TextButton` without shapes in your diff?
75. Audit boxes in `docs/ui-audit.md` ticked for what you fixed, and device-only checks (24, 64, 71-73, 83, 123, 124) listed as done or not done?
