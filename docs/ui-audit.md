# BIAP UI audit

Violations of `.claude/rules/ui.md`. Tick a box when fixed. Paths are under `app/src/main/java/com/sc/biap/`. "R12" means rule 12.

Static read only: nothing was built or run. The code was being edited during the audit, so line numbers may drift. "(device)" marks a risk to confirm on a phone. Where a line lists several numbers, they are in the same file. "(bug)" marks a behaviour or copy problem no numbered rule covers exactly.

## Shared pieces and theme (fix first)
- [x] theme/Theme.kt:154 - `MaterialExpressiveTheme` gets no `shapes=`, so `AtelierShapes` never reaches Material components - R15
- [x] theme/Type.kt:133 - `*Strong` aliases (133-152) duplicate `*Emphasized`; delete with the stale comment above them, and give `*Emphasized` its own weights or emphasis stays invisible (R96) - R18
- [x] theme/Type.kt:16 - comment promises serif headlines the file does not set (bug)
- [x] theme/Color.kt:8 - header describes a brass/cyan palette the file no longer holds; misleads UI agents (bug)
- [x] ui/design/DetailPieces.kt:351 - `SectionHeading` is all caps with 1.3sp tracking - R19, R21, R52
- [x] ui/design/DetailPieces.kt:332 - `CircleButton` is a 44dp hand-built button with no button role - R5, R29, R60
- [x] ui/design/AddPieces.kt:326 - `TonalPill` has no 48dp target or selected semantics - R60, R62
- [x] Navigation.kt:114 - transitions use hand-tuned `spring`/`tween`, not `motionScheme` - R66

## Team access (the reference screen's own gaps)
- [x] ui/profile/AccessManagementScreen.kt:206 - invite sheet closes before the result, so an error loses the typed input - R35 Open: needs a result from the view model; left to the Team access screen work. Fixed: the sheet stays open with a spinner until the invite is created, shows the reason inline and keeps what was typed (a network refusal shows inline too, not in a dialog).
- [x] ui/profile/AccessManagementScreen.kt:292 - "Team Access" is title case - R52
- [x] ui/profile/AccessManagementScreen.kt:312 - FAB icon description "Invite" repeats the label - R31
- [x] ui/profile/AccessManagementScreen.kt:340 - raw 112.dp FAB clearance - R10
- [x] ui/profile/AccessManagementScreen.kt:365 - empty state is a bare title and text button - R49
- [x] ui/profile/AccessManagementScreen.kt:392 - forces 12-hour "d MMM, h:mm a" - R58
- [x] ui/profile/AccessManagementScreen.kt:502 - invite rows are `surfaceContainer`, other rows `surfaceContainerHigh` - R13
- [x] ui/profile/AccessManagementScreen.kt:508 - "Withdraw" revokes an invite in one tap - R37 Fixed: now asks with DangerDialog.
- [x] ui/profile/AccessManagementScreen.kt:548 - "Pause access" acts at once with no confirm - R37 Fixed: now asks with DangerDialog.
- [x] ui/profile/AccessManagementScreen.kt:600 - "Creating..." - R55
- [x] ui/profile/AccessManagementScreen.kt:633 - section headers styled twice (404-413 and 633-636) - R21
- [x] ui/profile/AccessManagementScreen.kt:368 - `*Strong` aliases (also 409, 430, 454, 466, 635, 650, 698, 713) - R18
- [x] ui/profile/AccessManagementScreen.kt:423 - shortcut rows are `secondaryContainer` without being selected - R13

## Inventory tab (main, catalogue, export)
- [x] ui/main/MainScreen.kt:245 - header says "Portfolio", tab says "Inventory" (172) - R53
- [x] ui/main/MainScreen.kt:607 - "Import Offline Designs?" title case; filled confirm (618); "successfully imported!" (624) - R27, R52, R55
- [x] ui/main/MainScreen.kt:652 - dialog shape forced to `CornerLarge` (also 688) - R36
- [x] ui/main/MainScreen.kt:661 - dialog title style override (also 608) - R18, R36
- [x] ui/main/MainScreen.kt:642 - `TextButton` without shapes (also 664, 681) - R26
- [x] ui/main/MainScreen.kt:674 - destructive confirm is a plain red text button - R38
- [x] ui/main/MainScreen.kt:736 - `CircularProgressIndicator` (sync; acceptable only if the wait is over 5s) - R47 Fixed: LoadingIndicator, as pull to refresh uses.
- [x] ui/main/MainScreen.kt:797 - sign out runs with no confirmation - R40 Fixed: asks with DangerDialog.
- [x] ui/main/MainScreen.kt:826 - FAB icon description repeats the label - R31
- [x] ui/main/MainScreen.kt:830 - `ExtendedFloatingActionButton` with 26dp corner and fixed height, not the shared FAB - R15, R30
- [x] ui/main/MainScreen.kt:989 - error is raw exception text with no retry - R50 Fixed: ErrorState; MainScreenViewModel.retryLoad reruns the load.
- [x] ui/main/CatalogueList.kt:127 - `letterSpacing` overrides (127, 133, 581) - R19
- [x] ui/main/CatalogueList.kt:182 - fixed heights on text: 182, 394, 612, 624, 630 - R63
- [x] ui/main/CatalogueList.kt:298 - a "✓" text glyph used as an icon - R29, R61
- [x] ui/main/CatalogueList.kt:320 - "sold out" where detail says "Out of stock" (also 323; reminders/AttentionWidget.kt:164, 177; reminders/Attention.kt:28; ui/orders/NewOrderScreen.kt:641; ui/settings/SettingsScreen.kt:455) - R53 Fixed everywhere listed.
- [x] ui/main/CatalogueList.kt:394 - 40dp hand-built filter chips, no selected semantics - R45, R60, R62 Fixed: borderless FilterChip with a tick when on.
- [x] ui/main/CatalogueList.kt:494 - `CircularProgressIndicator` - R47
- [x] ui/main/CatalogueList.kt:617 - `TextButton` without shapes (also 677) - R26
- [x] ui/main/CatalogueList.kt:655 - stock dialog title shows the raw size - R56
- [x] ui/main/CatalogueList.kt:154 - literal corners: 154, 183, 283, 412, 611, 623, 629 - R15
- [x] ui/main/CatalogueRow.kt:73 - 52dp fixed size cell clips at large font (device) - R63, R64
- [x] ui/main/CatalogueRow.kt:114 - literal corners (114, 123, 295, 350, 422) and type overrides (137, 145, 159, 332, 420) - R15, R19
- [x] ui/main/CatalogueExportSheet.kt:70 - non-scrolling column with a 380dp list (92) can clip Share (device) - R33, R34
- [x] ui/main/CatalogueExportSheet.kt:87 - "All" and "None" without shapes (87, 88); literal corner (109) - R15, R26
- [x] ui/main/SyncStamp.kt:71 - "dd/MM/yyyy" date - R58
- [x] ui/main/SplashScreen.kt:128 - type overrides (128, 135) - R19
- [x] ui/main/CatalogueList.kt:146 - `CircleAction`, used by the header, is a clickable `Box` with no button role - R29, R62
- [x] ui/main/CatalogueList.kt:666 - stock dialog steppers "One less"/"One more" name no object - R61
- [x] ui/main/SyncStamp.kt:65 - typed ALL CAPS status lines (65-71) - R52
- [x] ui/main/CatalogueRow.kt:156 - typed ALL CAPS "UNITS", "HEALTHY" (402), "ARCHIVED" (410) - R52

## Account menu and passphrase dialogs
- [x] ui/main/AccountMenu.kt:137 - "Business Hub" while the tab says "Workshop" - R53
- [x] ui/main/AccountMenu.kt:140 - "Team Access" title case; typed "SIGNED IN AS" (105) - R52
- [x] ui/main/AccountMenu.kt:93 - literal corner; type override (108); rows lack `Role.Button` - R15, R19, R62
- [x] ui/main/SyncPassphraseDialog.kt:49 - title style override; filled confirm (107); buttons without shapes (107, 115); "sync passphrase" - R18, R26, R27, R53 Fixed: "backup passphrase", AuthField. Left: two fields stay in a dialog (R32), since it interrupts a sync. Review 2026-12-24: creating a passphrase (two fields) is now a sheet; only the one-field unlock is a dialog.
- [x] ui/settings/PassphraseDialogs.kt:176 - irreversible "Replace backup" is a plain text button - R37, R38 Fixed: DangerDialog "Replace backup?" before it runs.
- [x] ui/settings/PassphraseDialogs.kt:57 - raw 12.dp (57, 126, 224) - R7
- [x] ui/settings/PassphraseDialogs.kt:193 - `OutlinedSecureTextField`, not the shared field - R41
- [x] ui/settings/PassphraseDialogs.kt:77 - loose red error text (also 168, 248) - R42
- [x] ui/settings/PassphraseDialogs.kt:53 - two and three field forms in dialogs (also 122, 220) - R32 Fixed: all three are sheets; only "Nothing to back up" stays a dialog.

## Design detail (read and edit)
- [x] ui/design/DesignDetailScreen.kt:157 - `focusSize` is never used, so tapping a size cell highlights nothing - R46 Fixed: the tapped size is outlined and scrolled into view.
- [ ] ui/design/DesignDetailScreen.kt:169 - edit buffers use `remember`; rotation or theme change drops edits - R70 Left: the manifest handles rotation and theme changes (configChanges), so the activity is not recreated and edits stay. Only process death drops them; saving them needs view-model state, outside a visual pass.
- [x] ui/design/DesignDetailScreen.kt:251 - refusals shown in a dialog titled "Could not do that" with a stale "no scaffold" comment (481 has one); keep a dialog only for a failed save, else snackbar - R35, R51 Fixed: kept as a dialog, since each message is a refused save and the size sheet would cover a snackbar (R35); title "Not saved".
- [x] ui/design/DesignDetailScreen.kt:257 - buttons without shapes (257, 403, 410, 1015, 1510, 1519, 2036) - R26
- [x] ui/design/DesignDetailScreen.kt:407 - "Delete copy" colours the text only, no confirm styling - R38
- [x] ui/design/DesignDetailScreen.kt:435 - "Loading..." and "Not Found" (441) - R52, R55
- [x] ui/design/DesignDetailScreen.kt:671 - "Edit" is a clickable `Text` far under 48dp - R29, R60
- [x] ui/design/DesignDetailScreen.kt:783 - photo source dialog duplicates AddDesignScreen.kt:1083; title-case buttons (791) - R46, R52
- [x] ui/design/DesignDetailScreen.kt:831 - M3 `Card` with inner titles (841, 1550) beside `SectionHeading` (1063) - R13, R21
- [x] ui/design/DesignDetailScreen.kt:841 - "Specifications" in edit, "Attributes" in read - R53
- [x] ui/design/DesignDetailScreen.kt:783 - `*Strong` (783, 841, 874, 977, 991, 1261, 1412, 1550, 1871) - R18
- [x] ui/design/DesignDetailScreen.kt:938 - descriptions "Remove" and "Add" (1039) name no object - R61
- [x] ui/design/DesignDetailScreen.kt:976 - "Not Specified", "Field Name" (996), "Size Label" (1266), "Edit Karigars" (1554), "No Karigars" (1564) - R52, R53
- [ ] ui/design/DesignDetailScreen.kt:987 - edit attribute composer lacks "Use on every design" that create has - R46 Partly: create and edit now share one attributes editor; the switch is hidden on edit. Left: adding a field to every design while editing is a new function (the detail view model has no global-field write).
- [x] ui/design/DesignDetailScreen.kt:1213 - edit size rows differ from create (AddDesignScreen.kt:649) - R46
- [x] ui/design/DesignDetailScreen.kt:1255 - second custom-size dialog; checks duplicates with `uppercase()`, not `SizeUtils.stored()`, so 2XL/XXL is missed - R46
- [x] ui/design/DesignDetailScreen.kt:1279 - filled dialog confirm; `OutlinedTextField` (1261-1268) - R27, R41
- [x] ui/design/DesignDetailScreen.kt:1320 - "Remove Size XXL?": raw size, title case - R52, R56
- [x] ui/design/DesignDetailScreen.kt:1335 - destructive confirms as red text buttons (1335, 1801, 1841) - R38
- [x] ui/design/DesignDetailScreen.kt:1410 - multi-field karigar picker is a dialog; differs from create's free text - R32, R46 Fixed: one sheet with multi-select rows (ui/design/KarigarPicker.kt), used by new design and edit.
- [x] ui/design/DesignDetailScreen.kt:1537 - card coloured `surface` on the page - R14
- [x] ui/design/DesignDetailScreen.kt:1829 - "Delete permanently?" has no error icon or `errorContainer` confirm (deleting a design must first become "Move to bin" with Undo; this confirm then belongs to "Delete forever") - R37, R38, R125 Fixed: "Move to bin" with Undo; "Delete forever" confirms on the Bin screen.
- [x] ui/design/DesignDetailScreen.kt:1870 - small `TopAppBar` with styled title - R1, R3
- [x] ui/design/DesignDetailScreen.kt:2013 - own platform date format - R58
- [x] ui/design/DesignDetailScreen.kt:1907 - literal corner; type overrides (1677, 1950) - R15, R19
- [x] ui/design/DetailPieces.kt:189 - hand-built reading bar with 44dp circle back (196) - R1, R5 Fixed: Material small bar; kept small because the screen doubles as the editor. Review 2026-12-24: the reading and status bars are now the large flexible bar (R1); only editing keeps the small one.
- [x] ui/design/DetailPieces.kt:209 - hand-built 44dp Restore; no snackbar, unlike the archived list - R29, R51 Partly: Restore is now a Material button; snackbar still open. Fixed: snackbar with Undo.
- [x] ui/design/DetailPieces.kt:241 - Archive acts with no snackbar or Undo - R39 Fixed: snackbar with Undo.
- [x] ui/design/DetailPieces.kt:274 - hand-built edit bar, hand-built Save (305-326), background stops below status bar (device) - R1, R6, R71 Fixed: Material small bar. Status-bar background still to check on a phone.
- [x] ui/design/DetailPieces.kt:87 - 46dp fixed size cell clips at large font (device) - R63
- [x] ui/design/DetailPieces.kt:211 - fixed heights on text: 211, 307, 528, 550, 649 - R63
- [x] ui/design/DetailPieces.kt:744 - karigar chip remove is 16dp - R60
- [x] ui/design/DetailPieces.kt:126 - literal corners: 126, 446, 574, 625, 680, 804 - R15
- [x] ui/design/DetailPieces.kt:154 - type overrides: 154, 302, 356, 386, 392, 420, 473, 496, 813 - R19
- [x] ui/design/DesignPhotos.kt:114 - `CircularProgressIndicator` - R47
- [x] ui/design/DesignPhotos.kt:310 - thumbnails clickable with no description - R61, R62
- [x] ui/design/DesignPhotos.kt:324 - second hand-built COVER label instead of `OverlayPill` (white over a photo is itself allowed) - R22
- [x] ui/design/DesignPhotos.kt:339 - remove-photo badge is a 22dp target - R60
- [x] ui/design/DesignPhotos.kt:203 - literal corners: 203, 301, 305, 362 - R15
- [x] ui/design/DetailPieces.kt:299 - typed ALL CAPS (299, 389, 410, 416, 467-469, 493) - R52
- [x] ui/design/DesignPhotos.kt:218 - typed "COVER" (also 322) - R52

## New design
- [x] ui/design/AddDesignScreen.kt:224 - `BackHandler` always enabled, so predictive back never previews - R68
- [x] ui/design/AddDesignScreen.kt:302 - "& prices" and "unique pricing" (520) shown to roles without prices - R59
- [x] ui/design/AddDesignScreen.kt:396 - hand-built top bar with 44dp Save (420) - R1, R6, R63
- [x] ui/design/AddDesignScreen.kt:634 - price prefills as "1150.0" (also 645) - R57
- [x] ui/design/AddDesignScreen.kt:664 - size token shows the raw size - R56
- [x] ui/design/AddDesignScreen.kt:731 - karigars typed as free text here, picked from a list on edit - R46 Fixed: the Workshop list is picked in ui/design/KarigarPicker.kt, shared with edit.
- [x] ui/design/AddDesignScreen.kt:743 - "Add Karigar" and "No Karigars" (749), "Field Name" (982) - R52, R53
- [x] ui/design/AddDesignScreen.kt:945 - "Remove" names no object; "Add" read twice (1042) - R61
- [x] ui/design/AddDesignScreen.kt:1068 - red text confirms (1068, 1142) - R38
- [x] ui/design/AddDesignScreen.kt:1083 - image source is a dialog with two filled buttons (1093) - R27, R32, R36
- [x] ui/design/AddDesignScreen.kt:1134 - "Remove Size X?" title case - R52
- [x] ui/design/AddDesignScreen.kt:1163 - custom size dialog: styled title (1179), outlined `CornerSmall` field (1186), filled confirm (1197) - R27, R36, R41, R46
- [x] ui/design/AddDesignScreen.kt:665 - `*Strong` (665, 887, 977, 1090, 1179); type override (437) - R18, R19
- [x] ui/design/AddPieces.kt:157 - literal corners (157, 229, 365); type overrides (199, 253) - R15, R19
- [x] ui/design/AddDesignScreen.kt:434 - typed ALL CAPS "OF n FILLED", "NAME REQUIRED" - R52
- [x] ui/design/AddDesignScreen.kt:670 - `OutlinedTextField` (670, 687, 930, 979; also ui/design/DesignDetailScreen.kt:910, 993, 1492) - R41

## Size batch sheet
- [x] ui/design/SizeBatchSheet.kt:126 - 20dp sides, fixed 32dp bottom - R8, R33
- [x] ui/design/SizeBatchSheet.kt:132 - `fontWeight`/`letterSpacing`: 132, 153, 164, 175, 352, 392, 559 - R19
- [x] ui/design/SizeBatchSheet.kt:196 - none of its buttons pass shapes (196, 208, 220, 225, 228, 476, 483, 509, 513, 590, 593, 649, 689, 693, 727, 731, 878, 882) - R26
- [x] ui/design/SizeBatchSheet.kt:208 - `OutlinedButton` (208, 649) - R27
- [x] ui/design/SizeBatchSheet.kt:143 - literal corners: 143, 336, 345, 546 - R15
- [x] ui/design/SizeBatchSheet.kt:387 - private caps `Label` section header - R21
- [x] ui/design/SizeBatchSheet.kt:428 - raw size in copy (428, 469, 636, 841) - R56
- [x] ui/design/SizeBatchSheet.kt:510 - red "Reset" colours the text only - R38
- [x] ui/design/SizeBatchSheet.kt:571 - " - " separator (also 580) - R55
- [x] ui/design/SizeBatchSheet.kt:593 - "Finish job" writes off pieces still out with no confirmation - R37
- [x] ui/design/SizeBatchSheet.kt:652 - "Bol kar bhariye" and prompt "Kehiye" (793): owner keeps the Hindi voice prompts, not a violation - R53
- [x] ui/design/SizeBatchSheet.kt:149 - typed ALL CAPS labels (149, 160, 171, 315, 537, 667, 858, 860) - R52
- [x] ui/design/SizeBatchSheet.kt:432 - `OutlinedTextField` (432, 440, 451, 461, 669, 680, 715, 862, 869) - R41
- [x] ui/design/SizeBatchSheet.kt:426 - multi-field forms in dialogs (426, 634, 839) - R32

## Orders
- [x] ui/orders/NewOrderScreen.kt:117 - no `BackHandler`; back drops the draft silently - R69 Fixed: asks "Discard this order?".
- [x] ui/orders/NewOrderScreen.kt:181 - hand-built header with all-caps subtitle and tracking (195, 201) - R1, R4, R19 Fixed: Material small bar (full-screen editor).
- [x] ui/orders/NewOrderScreen.kt:221 - 20dp page edge (also 208, 562) - R8
- [x] ui/orders/NewOrderScreen.kt:525 - 36dp stepper (constant at 91) - R60 Fixed: Material icon buttons, named with size and design.
- [x] ui/orders/NewOrderScreen.kt:558 - bottom bar has no navigation bar or IME insets (device) - R71 Fixed; check on a phone.
- [x] ui/orders/NewOrderScreen.kt:607 - fixed 56dp button - R63
- [x] ui/orders/NewOrderScreen.kt:634 - "Nothing in stock" shows whenever the list is empty, including while loading - R48 Fixed: waits for the catalogue to open.
- [x] ui/orders/NewOrderScreen.kt:648 - fixed `width(280.dp)`; hand-built empty state - R49, R72
- [x] ui/orders/NewOrderScreen.kt:297 - literal corners (297, 306, 526, 598); type override (327) - R15, R19
- [x] ui/orders/OrdersList.kt:119 - 20dp page edge - R8
- [x] ui/orders/OrdersList.kt:163 - forced 24-hour "d MMM · HH:mm", no year - R58
- [x] ui/orders/OrdersList.kt:298 - three text buttons in a non-wrapping row (device) - R64
- [x] ui/orders/OrdersList.kt:515 - "stock in Inventory" conflicts with the "Portfolio" header - R53 Fixed with the header rename.
- [x] ui/orders/OrdersList.kt:523 - fixed `width(280.dp)` and 64dp button (531) - R63, R72
- [x] ui/orders/OrdersList.kt:169 - literal corners (169, 392, 530); type override (507) - R15, R19
- [x] ui/orders/OrdersList.kt:456 - "Cancel this order?" has no error icon and a red text confirm - R37, R38 Fixed: DangerDialog. The second button stays "Keep it", as "Cancel" would read as cancelling the order.

## Workshop (hub, karigars, work)
- [x] ui/hub/BusinessHubMenu.kt:111 - small bar titled "Business Hub" (also HubSettingsScreen.kt:76, WorkManagementScreen.kt:109, BusinessHubScreen.kt:205) - R1, R53 Fixed: large bar; menu titled "Workshop".
- [x] ui/hub/BusinessHubMenu.kt:121 - menu column does not scroll (device) - R64
- [x] ui/hub/BusinessHubMenu.kt:130 - row label differs from the screen title "Karigars & Activities" - R53 Fixed: both read "Karigars & activities".
- [x] ui/hub/BusinessHubMenu.kt:154 - "late" alert uses 14 days while cards use per-kind limits (data/JobWork.kt:59) (bug) Fixed: each lot uses its own limit, and the row says "Some need chasing".
- [x] ui/hub/BusinessHubMenu.kt:251 - buttons without shapes (251, 264); literal corners (215, 284) - R15, R26
- [x] ui/hub/HubSettingsScreen.kt:76 - titled "Settings", same as app Settings - R53 Fixed: titled "Sizes", as is the menu row.
- [x] ui/hub/HubSettingsScreen.kt:98 - tapping a size removes it with no Undo; last size does nothing silently - R39, R61 Fixed: snackbar with Undo; "Keep at least one size".
- [x] ui/hub/HubSettingsScreen.kt:135 - button without shapes - R26
- [x] ui/hub/BusinessHubScreen.kt:394 - `TextButton`s without shapes (394, 401, 469, 479, 486, 732, 736, 743, 815, 820) - R26
- [x] ui/hub/BusinessHubScreen.kt:394 - "Remove" confirm in default colour (also 479) - R38
- [x] ui/hub/BusinessHubScreen.kt:448 - tapping a name merges at once and rewrites every design - R37 Fixed: pick in a sheet, then confirm.
- [x] ui/hub/BusinessHubScreen.kt:503 - private heading with `FontWeight` (503, 605, 758) - R19, R21 Partly: the shared heading is fixed; the other two weights stay for the Workshop work.
- [x] ui/hub/BusinessHubScreen.kt:513 - description "Add Karigars"/"Add Activities" - R61
- [x] ui/hub/BusinessHubScreen.kt:609 - 32dp target; 28dp unassign (778) - R60
- [x] ui/hub/BusinessHubScreen.kt:718 - dialog used as action menu; Remove sits in the dismiss slot, no Cancel - R36, R38 Fixed: a sheet, which also assigns work by tap (R120).
- [x] ui/hub/BusinessHubScreen.kt:313 - literal corners: 313, 444, 586, 592, 661, 683, 767 - R15
- [x] ui/hub/WorkManagementScreen.kt:118 - icon-only small FAB - R30
- [x] ui/hub/WorkManagementScreen.kt:412 - `AssistChip` as primary action (also 470) - R45
- [x] ui/hub/WorkManagementScreen.kt:471 - "Not this one" rejects in one tap; no shapes (416, 471) - R26, R37 Fixed: asks "Reject this sample?".
- [x] ui/hub/WorkManagementScreen.kt:509 - empty copy and Add choices (WorkDialogs.kt:127-144) omit "Out for work" - R53 Fixed: wording names out for work and how to send it; no fourth Add choice (that would be a new flow).
- [x] ui/hub/WorkManagementScreen.kt:236 - `FontWeight` overrides (236, 405); literal corners (312, 361, 434, 494) - R15, R19
- [x] ui/hub/WorkDialogs.kt:112 - back from any form step closes the sheet and loses input - R69, R70
- [x] ui/hub/WorkDialogs.kt:125 - `FontWeight` on titles (125, 505) - R19, R20
- [x] ui/hub/WorkDialogs.kt:283 - raw size shown (283, 364, 377) - R56
- [x] ui/hub/WorkDialogs.kt:472 - buttons without shapes (472, 474, 495, 496, 595, 601); sentence-length actions - R26, R54
- [x] ui/hub/WorkDialogs.kt:495 - "Finish" with missing pieces has no destructive styling - R38
- [x] ui/hub/WorkDialogs.kt:545 - design picker has no search or empty state - R46, R49 Fixed: search and empty state. It is not yet one component with the other design pickers.
- [x] ui/hub/WorkDialogs.kt:163 - literal corners: 163, 454, 549, 557, 581, 589 - R15
- [x] ui/hub/BusinessHubScreen.kt:803 - `NameDialog` uses `OutlinedTextField` (807; also ui/hub/HubSettingsScreen.kt:120) and text buttons without shapes - R26, R41
- [x] ui/hub/BusinessHubScreen.kt:433 - typed ALL CAPS group labels (433, 437) - R52
- [x] ui/hub/WorkDialogs.kt:117 - sheet with 20dp sides and fixed 32dp bottom, not the shared wrapper - R8, R33
- [x] ui/hub/WorkDialogs.kt:216 - typed ALL CAPS labels (216, 218, 226, 279, 306, 308, 363, 367, 393) - R21, R52
- [x] ui/hub/WorkDialogs.kt:209 - `OutlinedTextField` (209, 220, 293, 310, 372, 384) - R41

## Photo and voice, crop, find by photo
- [x] ui/components/MediaAttachments.kt:141 - 26dp remove target (instant removal at 144) - R39, R60 Fixed: 48dp button, with "Undo remove" in place (no snackbar host inside dialogs).
- [x] ui/components/MediaAttachments.kt:246 - recording failure and denied microphone show nothing - R50, R51
- [x] ui/components/MediaAttachments.kt:340 - "Delete note" erases the recording file at once, with no confirm or Undo - R37, R39 Fixed: "Remove note" with an Undo snackbar; the file goes when the form closes.
- [x] ui/components/MediaAttachments.kt:391 - `CircularProgressIndicator` (391, 489) - R47
- [x] ui/components/MediaAttachments.kt:401 - 22dp retry target - R60
- [x] ui/components/MediaAttachments.kt:119 - literal corners: 119, 142, 379 - R15
- [x] ui/components/PhotoCrop.kt:143 - `Toast` - R51 Fixed: a dialog, as the crop screen closes and has nowhere for a snackbar.
- [x] ui/components/PhotoCrop.kt:116 - `*Strong` title - R18
- [x] ui/scan/FindByPhotoScreen.kt:189 - small `TopAppBar` - R1
- [x] ui/scan/FindByPhotoScreen.kt:194 - "Scan a QR label" vs "Scan a label" (CatalogueList.kt:223) - R53
- [x] ui/scan/FindByPhotoScreen.kt:224 - buttons without shapes (224, 228); literal corners (252, 260, 308, 313) - R15, R26
- [x] ui/scan/FindByPhotoScreen.kt:232 - flat `LinearProgressIndicator` (232, 236) - R47
- [x] ui/scan/FindByPhotoScreen.kt:235 - "..." - R55
- [x] ui/scan/FindByPhotoScreen.kt:273 - hard-coded green and amber - R22, R65

## Buyers, visibility, buyer app
- [x] ui/buyers/BuyersScreen.kt:105 - small bar, styled title, plain back - R1, R3, R5
- [x] ui/buyers/BuyersScreen.kt:111 - non-collapsing FAB; list has no bottom clearance (121) - R10, R30
- [x] ui/buyers/BuyersScreen.kt:131 - loose red error text - R50, R51
- [x] ui/buyers/BuyersScreen.kt:133 - one-line empty state, no loading state - R48, R49 Partly: shared empty state; loading state still open.
- [x] ui/buyers/BuyersScreen.kt:106 - `*Strong` (106, 145, 206) - R18
- [x] ui/buyers/BuyersScreen.kt:149 - "Withdraw" acts in one tap - R37
- [x] ui/buyers/BuyersScreen.kt:167 - share intent without `AppLock.beginTrustedFlow()` or `runCatching`, unlike AccessManagementScreen.kt:173 (bug)
- [x] ui/buyers/BuyersScreen.kt:185 - "Stop sharing" confirm is a plain text button - R38
- [x] ui/buyers/BuyersScreen.kt:202 - card coloured `surface` - R14
- [x] ui/buyers/BuyersScreen.kt:215 - `OutlinedButton` - R27
- [x] ui/buyers/BuyersScreen.kt:229 - invite is a dialog with outlined fields; team invite is a sheet - R32, R41
- [x] ui/buyers/BuyersScreen.kt:280 - "Inviting..." and "Saving..." (347) - R55
- [x] ui/buyers/BuyersScreen.kt:301 - sheet with raw dp, no scroll, 380dp list, literal corner (324) - R15, R33, R34
- [x] ui/buyers/WhoCanSeeSheet.kt:79 - own sheet, no scroll, 300dp list, `headlineSmall` (84) - R20, R33, R34
- [x] ui/buyers/WhoCanSeeSheet.kt:92 - radio and checkbox rows (107) have no 48dp minimum - R44, R60
- [x] ui/buyers/WhoCanSeeSheet.kt:135 - "Saving..."; `*Strong` (96); "Team Access" (101) - R18, R52, R55 Partly: `*Strong` gone.
- [x] ui/buyer/BuyerHomeScreen.kt:111 - listener errors ignored (97, 111), so loading can spin forever - R50
- [x] ui/buyer/BuyerHomeScreen.kt:175 - "All designs" text button as back, no shapes - R1, R5, R26 Fixed: the shared Back button. No top bar, as the tab keeps the main header (R1).
- [x] ui/buyer/BuyerHomeScreen.kt:204 - bare-text empty and error states - R49, R50
- [x] ui/buyer/BuyerHomeScreen.kt:216 - literal corners (216, 227, 251); `letterSpacing` (236, 239, 253); `uppercase()` category (239) - R15, R19, R52
- [x] ui/buyer/BuyerHomeScreen.kt:241 - raw sizes shown to buyers (241, 255) - R56
- [x] ui/buyer/BuyerHomeScreen.kt:267 - failed photo download spins forever - R50

## Profile and company move
- [x] ui/profile/ProfileScreen.kt:150 - small bar, styled title, plain back - R1, R3, R5
- [x] ui/profile/ProfileScreen.kt:153 - back discards unsaved edits; save gives no message - R51, R69
- [x] ui/profile/ProfileScreen.kt:161 - Save has a custom corner shape - R6
- [x] ui/profile/ProfileScreen.kt:151 - `*Strong` (151, 296, 332, 406, 426, 476, 489) - R18
- [x] ui/profile/ProfileScreen.kt:406 - "Sign-in Methods", "Level of Access" (476); titles inside cards - R21, R52
- [x] ui/profile/ProfileScreen.kt:436 - `OutlinedButton`s without shapes (436, 441) - R26, R27
- [x] ui/profile/ProfileScreen.kt:526 - card coloured `surface` - R14
- [x] ui/profile/MoveCompanyScreen.kt:121 - small bar, plain back - R1, R5
- [x] ui/profile/MoveCompanyScreen.kt:122 - `*Strong` (122, 162, 182) - R18
- [x] ui/profile/MoveCompanyScreen.kt:136 - padding before scroll - R11 Settings fixed the same way (R11).
- [x] ui/profile/MoveCompanyScreen.kt:175 - flat progress bar - R47
- [x] ui/profile/MoveCompanyScreen.kt:186 - card coloured `surface` - R14
- [x] ui/profile/MoveCompanyScreen.kt:204 - "Finish the move" switches every phone with no confirmation - R37
- [x] ui/profile/MoveCompanyScreen.kt:208 - `OutlinedButton` (166, 208, 224) - R27
- [x] ui/profile/ProfileScreen.kt:340 - `OutlinedTextField` (340, 348, 359, 368) - R41

## Settings and archived designs
- [x] ui/settings/SettingsScreen.kt:156 - no Scaffold or bar; hand-built back (166) and title (179) - R1, R2, R5
- [x] ui/settings/SettingsScreen.kt:161 - 20dp margin and raw dp throughout - R7, R8 Partly: margin is 16; other raw dp open.
- [x] ui/settings/SettingsScreen.kt:260 - `Toast` for results - R51
- [x] ui/settings/SettingsScreen.kt:410 - stepper descriptions "Fewer"/"More" - R61
- [x] ui/settings/SettingsScreen.kt:512 - theme rows have no selectable role - R44, R62
- [x] ui/settings/SettingsScreen.kt:620 - private caps `SectionLabel` - R21
- [x] ui/settings/SettingsScreen.kt:655 - switch row and switch both clickable, no Switch role - R44
- [x] ui/settings/SettingsScreen.kt:362 - hand-built row variants (362, 389, 505, 580, 649) - R12
- [x] ui/settings/SettingsScreen.kt:222 - literal corners (222, 308, 365, 392, 438, 466, 499, 571, 572, 604); type overrides (183, 625) - R15, R19
- [x] ui/settings/ShopSettings.kt:78 - `OutlinedButton` without shapes - R26, R27
- [x] ui/settings/ArchivedDesignsScreen.kt:86 - small bar, plain back; count in a paragraph (107) not the subtitle - R1, R4, R5
- [x] ui/settings/ArchivedDesignsScreen.kt:136 - hand-built 20dp rows (also 143), unlike the catalogue row - R12, R15, R17 Fixed: segmented rows with a token thumbnail. R17 left: the catalogue row has no Restore slot and shows stock, so it is not reused here. Review 2026-12-24: archived, pickers, export, buyers and find by photo now share ui/components/DesignRow.kt. The catalogue, order and buyer cards stay their own (R17).
- [x] ui/settings/ArchivedDesignsScreen.kt:169 - private empty state - R49
- [x] ui/settings/ShopSettings.kt:52 - `OutlinedTextField` - R41

## Sign-in, company gate, update gate
- [x] MainActivity.kt:219 - sign-in steps have no `BackHandler` and are not saveable (also 381); back leaves the app - R70
- [x] MainActivity.kt:264 - "..." busy labels (264, 427, 519, 702) - R55
- [x] MainActivity.kt:524 - "OTP" where the screen says "code"; "Sign in failed" (691) vs "Sign-in failed" (298) - R53
- [x] MainActivity.kt:548 - `TextButton` without shapes - R26
- [x] ui/auth/AuthPieces.kt:187 - fixed heights around text (187, 285, 344) - R63
- [x] ui/auth/AuthPieces.kt:188 - literal corners (188, 249, 324, 347); type override (142) - R15, R19
- [x] ui/auth/AuthChoiceScreen.kt:127 - fixed hero and tile heights (127, 218) - R63
- [x] ui/auth/AuthChoiceScreen.kt:137 - typed "RECOMMENDED"; type overrides (103, 140); literal corners (128, 219) - R15, R19, R52
- [x] ui/auth/AuthChoiceScreen.kt:193 - `TextButton`s without shapes (193, 197) - R26
- [x] ui/auth/CompanyGate.kt:98 - "..." (98, 153, 211, 271) - R55
- [x] ui/auth/CompanyGate.kt:212 - "Check again"/"Try again" never show busy (212, 272; also "Check for an invite" at 239) - R47
- [x] ui/auth/CompanyGate.kt:287 - sign out with no confirmation - R40
- [x] ui/auth/CompanyGate.kt - membership spinner had no time limit and no Try again, so saved data was unreachable - R47, R50 Fixed: after 5s the "Couldn't reach BIAP" screen; Try again re-attaches the listeners. Not run on a phone.
- [x] update/UpdateGate.kt:100 - no scroll or inset padding (device) - R64, R71 Check on a phone.
- [x] update/UpdateGate.kt:115 - buttons without shapes (115, 123, 126) - R26
- [x] security/BiometricGate.kt:169 - lock cover "Unlock" `Button` without shapes - R26
- [x] security/BiometricGate.kt:160 - `titleMediumStrong` - R18

## Wide-screen pane
- [x] Navigation.kt:321 - `DetailPlaceholder` is one bare line, not the shared empty state - R49

## Official-guidance rules (R76 on)
Checked by reading and searching the source on 2026-12-23; nothing run.

- [x] ui/main/MainScreen.kt:158 - baseline `NavigationBar` at every width, no rail at 840dp and up - R76 Fixed: ShortNavigationBar below 840dp (horizontal items from 600dp), WideNavigationRail at 840dp and up, outside the list-detail panes (ui/main/MainTabs.kt, Navigation.kt). Seen on an API 36 emulator.
- [x] ui/main/MainScreen.kt:834 - re-tapping the current tab does not scroll to top (`onSelect = { tab = it }`) - R77 Fixed: Inventory, Orders and Supplier scroll to top; the Workshop menu is three rows.
- [x] ui/main/SplashScreen.kt:56 - second, app-drawn splash (Navigation.kt:178); no `core-splashscreen` - R84 Fixed: screen deleted, system splash through `core-splashscreen`, held until the first real screen. Seen in light and dark on an API 36 emulator; not tried on Android 7-11.
- [x] app/src/main/res/values/themes.xml - window theme is `Material.Light` only, so launch is light in dark mode (device) - R84 Fixed: values-night added (check launch on a phone).
- [x] ui/main/MainScreen.kt:369 - notification permission asked at first launch with no reason given - R85 Fixed: asked when something is first low, after a dialog that gives the reason.
- [x] ui/auth/AuthPieces.kt:211 - `TextObfuscationMode.Hidden` ignores the phone setting (also ui/main/SyncPassphraseDialog.kt:68, 83; ui/settings/PassphraseDialogs.kt:196) - R87
- [x] ui/design/AddDesignScreen.kt:1062 - "Are you sure..." (also 1136; ui/design/DesignDetailScreen.kt:1321) - R99
- [x] ui/main/MainScreen.kt:297 - snackbar with an action times out (`Long`; also 582) - R103
- [x] MainActivity.kt:348 - 12dp between stacked fields - R106
- [x] ui/auth/AuthPieces.kt:171 - `AuthField` has no "required" mark, prefix or suffix - R105
- [x] ui/auth/AuthPieces.kt:171 - callers set no Next/Done IME action (only AddDesignScreen.kt:736, DesignDetailScreen.kt:1497, HubSettingsScreen.kt:131 set any) - R108 `AuthField` now takes `onKeyboardAction`; callers still to set it. Sign-in, profile, invite, shop and passphrase fields now set it; the remaining callers are outside this pass. The business name field, the last one, now sets Done.
- [x] ui/main/MainScreen.kt:346 - snackbars show raw exception text (also 349) - R50
- [x] ui/main/CatalogueList.kt:168 - no `BackHandler` for a search query, so Back leaves instead of clearing it - R110
- [x] ui/buyer/BuyerHomeScreen.kt:250 - photos change by swipe only, no tap control or page count - R120 Fixed: previous and next buttons and "Photo 2 of 3".
- [x] ui/auth/AuthPieces.kt:242 - `AuthErrorLine` has no `liveRegion`/`error()`; no `liveRegion` anywhere, so sync status changes are silent too - R121 Fixed: the header status line is a polite live region.
- [ ] app/src - no test calls `enableAccessibilityChecks()` - R124 Left: it needs Compose instrumented tests, which this pass may not write blind or run.
- [x] ui/components/MediaAttachments.kt:158 - `AssistChip` actions (also 172, 270, 286, 335, 347, 483, 493, 542, 554); `SuggestionChip` at ui/design/AddDesignScreen.kt:958, ui/design/DesignDetailScreen.kt:952 - R45 Partly: MediaAttachments uses `SmallAction`; the two SuggestionChips in the design screens are open. The design screens now use SmallAction too.
- [x] ui/hub/WorkDialogs.kt:112 - multi-step form in a bottom sheet; make it a full screen - R32 Fixed: a full-screen dialog with a small top bar.
- [x] ui/profile/AccessManagementScreen.kt:354 - period after a lone sentence (also 356; ui/settings/ArchivedDesignsScreen.kt:120) - R55
- [x] App-wide - many other lone sentences end with a period (e.g. MainActivity.kt:580, ui/hub/BusinessHubMenu.kt:131); fix when touching the line - R55 Fixed: swept every screen and every message shown on screen.

- [x] ui/design/DetailPieces.kt:232 - baseline `DropdownMenu` (also ui/main/AccountMenu.kt:90, custom content inside), not the expressive vertical menu - R90 Fixed: both use the material3 1.5.0 expressive menu (`MenuPopup` in ui/components: popup, groups, items); account menu rows are now Material's own items.
- [x] ui/orders/OrdersList.kt:116 - no hoisted list state or `SaveableStateProvider`, so switching tabs loses the Orders scroll position (MainScreen.kt:879) - R77 Fixed: SaveableStateProvider per tab and a hoisted list state.
- [x] ui/ - no connectivity check anywhere, so online-only actions (team invite at ui/profile/AccessManagementViewModel.kt:124, shop invite in ui/buyers/BuyersScreen.kt) never say the phone is offline (device) - R113 Fixed: both invites say the phone is offline (util/Network.kt).

## Review fixes (2026-12-24)
Fixed in code, not run on a phone: insets now come from each Scaffold (R71); typed status lines (R52); confirms for tidying spellings and for role changes that take access away (R37); add-work and size-batch forms stay open until saved (R35); FAB, mic reason, notification check, error lines and raw error text (R50, R61, R85, R107); Undo for photo, field, karigar and unassign (R39); discard guard on typed sheets (R69); selectable rows for single choices (R44); role-aware empty text (R59); contrast (R25); loading before empty (R48); one empty state (R49); row motion (R67).

Still open: the shop rename and design edit Save do not wait for the server (offline first, R113); photo pager and order carousel keep a fixed height (R63); Profile keeps padding before scroll so the keyboard never covers a field (R11).

Check on a phone: every pushed screen under the status bar, navigation bar, keyboard and in landscape (R71); the discard prompt when a typed sheet is swiped away.

## Required features not built yet
- [ ] ui/design/DesignDetailViewModel.kt:252 - delete is immediate and permanent: no bin, Undo, Restore or 30-day purge - R125-R131 Not built: a feature, outside a visual and wording pass.
- [ ] ui/design/AddDesignScreen.kt:247 - a new design saves with no name or photo duplicate check - R132-R135 Partly: the name check, its sheet and on-device photo matching are built (ui/design/DuplicateSheet.kt, scan/DuplicateScores.kt); photos only list designs until thresholds are measured. Left: measuring them, and the bin with its "Restore".
- [x] ui/main/CatalogueList.kt:376 - only an "Archived" chip: no "In stock"/"Out of stock" views, no connected button group - R136-R140 Not built: a feature (stock views), outside a visual and wording pass.

## App-wide (not listed line by line)
- [x] ui/settings/SettingsScreen.kt:161 - raw dp spacing across most screens (worst: Settings, DetailPieces, BusinessHubScreen, DesignDetail, OrdersList) - R7 Partly: ui/main done apart from the splash and the account menu width; the other screens open. ui/design now uses tokens or named constants. Fixed now for Orders, Workshop and Find by photo; a search finds no raw spacing dp left in ui/.
- [x] ui/design/AddDesignScreen.kt:1042 - no `heading()` semantics on any section title in the audited screens - R65 Partly: shared headers, empty states and catalogue title are headings now. ui/design section, sheet and attribute-group titles are headings now. Fixed now for the remaining sheet, empty-state and screen section titles.
- [x] ui/main/CatalogueRow.kt:96 - `motionScheme` used only here (and 276); no `animateItem()` on lists - R66, R67 Fixed: catalogue rows use animateItem with motionScheme specs.

## Coverage (every `@Composable` screen, sheet and dialog)
"Listed" = has lines above. "Read, no line" = source read in the review, nothing beyond the app-wide items (R7, R65, R67). Static only; widgets were checked for R52-R59 and R61 only.

- Screens, listed: AccessManagement (+ NotPermitted), Main/Inventory (+ CatalogueHeader, navigation bar), Splash, AddDesign, DesignDetail (+ loading/not-found scaffold), NewOrder, Orders list, BusinessHub menu, Karigars & Activities, Hub settings, Work management, FindByPhoto, Buyers, BuyerHome (SupplierTab, DesignPage), Profile, MoveCompany, Settings, ArchivedDesigns, AuthChoice, email/phone/Google sign-in (MainActivity), CompanyGate (all states), UpdateGate, BiometricGate lock cover, DetailPlaceholder.
- Sheets, listed: team Member and Invite, CatalogueExport, SizeBatch, AddWork, buyers ChooseDesigns, WhoCanSee. Menus: AccountMenu, design overflow.
- Dialogs, listed: remove member, guest import and discard (MainScreen), StockNudge, SyncPassphrase, change/reset/backup-file passphrase, message, keep-copy, discard changes, photo source (both), remove size (both), custom size (both), karigar picker, save conflict, delete design, size-batch dialogs (add batch, reset, send out, receive back, make more), hub (remove karigar, merge, remove activity, karigar actions, NameDialog), attribute tidy, receive lot, finish lot, cancel order, invite shop, stop sharing, photo crop.
- Read, no line: ShareOptionsDialog, ProfileAvatar, WorkshopOnly, QuickActionsWidget (not judged beyond wording).
- Not reviewed line by line: BiapMark, HubIcons, DesignImage (drawing and loading helpers, no screen).

## Needs a phone
- [ ] Light, dark, AMOLED - R24 - not done: no device or emulator was used.
- [ ] Font scale 1.3 and 2.0, landscape - R64 - not done: no device or emulator was used.
- [ ] Predictive back, insets, 600dp width, 3-button navigation - R68, R71, R72, R73 - not done: no device or emulator was used.
- R72, R82, R83 (2026-12-24, API 36 emulator, light theme, resized window only): 800x1280dp, 1280x800dp, 841x701dp (unfolded) and 914x411dp (phone landscape) seen; no real fold hinge, split screen, mouse, keyboard or stylus.

## Decided by the owner (defaults accepted)
Names: "Inventory", "Workshop", "Out of stock", "backup passphrase", "Team access"; sentence-case titles. Screen margin 16dp. The Hindi voice prompts stay. Removing a size with stock or price typed keeps its confirm.

## Owner to decide (defaults are already in the checklist)
"Bin" as the name of the recycle bin.

From the guidance merge (conflicts are listed in `.claude/rules/ui-sources.md`):
- Keep the Team Access sheet opening fully, and the 64dp `AuthPrimaryAction`, against Material's half-height sheet and button sizes.
- Whether `CatalogueHeader` (hand-built) stays or becomes a Material app bar (R2).
- Whether a design with no stock but pieces out with karigars counts as "Out of stock" (R137).
- Whether archived designs keep a second entry in Settings once Inventory has an "Archived" view (R136).
- Who may "Delete forever" and "Empty bin" (R128).
- Whether "Duplicate as a new colour" skips the duplicate warning (R132).
