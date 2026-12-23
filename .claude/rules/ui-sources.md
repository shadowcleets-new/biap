---
paths:
  - ".claude/rules/ui.md"
---
# Sources for `ui.md`

Read on 2026-12-23 unless a date is given. "Opened" pages carry no page date. Some were served from a fetch cache dated 2026-12-21 to 2026-12-23. `m3` = https://m3.material.io, `dev` = https://developer.android.com.

## Numbered sources
- S1: dev/jetpack/androidx/releases/compose-material3 (1.5.0 stable 2026-11-18; 1.6.0 alpha only)
- S2: m3/components/buttons/specs, /buttons/guidelines, /buttons/accessibility, /icon-buttons/guidelines
- S3: m3/components/button-groups/specs, /button-groups/guidelines, /segmented-buttons/overview (May 2025)
- S4: m3/components/floating-action-button/overview, /extended-fab/overview (May 2025), /fab-menu/guidelines
- S5: m3/components/toolbars/guidelines
- S6: m3/components/app-bars/overview (May 2025)
- S7: m3/components/navigation-bar/overview, /navigation-bar/guidelines, /navigation-drawer/overview (May 2025)
- S8: m3/components/lists/specs, /lists/guidelines
- S9: m3/components/menus/overview (November 2025)
- S10: m3/components/loading-indicator/guidelines, /progress-indicators/guidelines
- S11: m3/styles/typography/type-scale-tokens; dev releases page above (1.6.0-alpha03 note, 2026-12-16) and material3-android-1.5.0 sources jar
- S12: m3/styles/shape/corner-radius-scale, /styles/motion/overview/how-it-works, /styles/color/roles, /blog/building-with-m3-expressive (2025-05-13)
- S13: dev/about/versions/16/behavior-changes-16; dev/develop/ui/compose/system/setup-e2e; dev/design/ui/mobile/guides/layout-and-content/edge-to-edge
- S14: dev/guide/navigation/custom-back/predictive-back-gesture; dev/develop/ui/compose/system/predictive-back-setup; dev/guide/navigation/navigation-3/animate-destinations; dev/design/ui/mobile/guides/patterns/predictive-back
- S15: dev/docs/quality-guidelines/core-app-quality (2026-12-02)
- S16: dev/docs/quality-guidelines/adaptive-app-quality/tier-3; dev/about/versions/17/changes/ff-restrictions-ignored; dev/develop/ui/compose/layouts/adaptive/use-window-size-classes; dev/reference/kotlin/androidx/compose/material3/adaptive/currentWindowAdaptiveInfoV2.composable
- S17: dev/develop/ui/compose/notifications/notification-permission; dev/training/data-storage/shared/photo-picker; dev/develop/ui/views/haptics/haptics-principles; dev/develop/ui/views/launch/splash-screen
- S18: dev/about/versions/17/behavior-changes-17
- S19: m3/foundations/content-design/style-guide/ux-writing-best-practices, /grammar-and-punctuation, /word-choice
- S20: dev/guide/navigation/principles
- S21: m3/components/snackbar/guidelines; dev/develop/ui/compose/components/snackbar; dev/reference/kotlin/androidx/compose/material3/SnackbarDuration
- S22: https://www.w3.org/TR/WCAG22/ (2024-12-12; written for web, applied to the app by us)
- S23: m3/components/dialogs/guidelines
- S24: m3/components/bottom-sheets/guidelines
- S25: m3/components/text-fields/guidelines; dev/develop/ui/compose/text/user-input
- S26: m3/components/search/guidelines, /components/chips/guidelines
- S27: dev/reference/kotlin/androidx/compose/material3/SwipeToDismissBox.composable
- S28: dev/topic/architecture/data-layer/offline-first; dev/design/ui/wear/guides/surfaces/tiles/states (Wear page, adapted); dev/reference/android/provider/MediaStore
- S29: dev/develop/ui/compose/accessibility/api-defaults and dev/guide/topics/ui/accessibility/apps (2026-12-09); /accessibility/semantics, /merging-clearing, /traversal, /testing; dev/about/versions/14/features (2026-12-22); dev/about/versions/16/behavior-changes-all; dev/reference/kotlin/androidx/compose/ui/MotionDurationScale; dev/reference/android/animation/ValueAnimator
- S30: m3/foundations/designing/color-contrast, /designing/structure, /designing/elements, /content-design/alt-text

## Where guidance and an older project rule disagreed
| Rule | Old rule | Guidance | Result |
|---|---|---|---|
| R55 | Full sentences end with a period | No period after a lone sentence [S19] | Guidance |
| R45 | Actions are `AssistChip` | Extra-small buttons replace assist and suggestion chips [S26] | Guidance |
| R47 | No `CircularProgressIndicator`, no timing | Nothing under 200ms; progress indicator (linear or circular) over 5s [S10] | Guidance |
| R32 | Any form of 2+ fields in a sheet | Multi-step keyboard forms are full screen [S23] | Guidance for multi-step; short forms keep the Team Access sheet (owner) |
| R35, R51 | Inline error for a failed save | A failure tied to no field goes in a basic dialog [S25] | Guidance |
| R106 | `Compact` (8) gap in sheets (R33) | At least 20dp between fields [S25] | Guidance between fields (24); other gaps stay 8 |
| R33 | Sheet opened fully | Modal sheet opens at half height, then pulls up [S24] | Guidance (owner, 2026-12-24) |
| R28, R92 | `AuthPrimaryAction` 64dp pill | Heights from `ButtonDefaults` [S2] | Guidance, medium height (owner, 2026-12-24) |

## Not covered
No official page was found for an archive pattern, a 30-day bin, or duplicate detection: those rules are project choices. Nothing here was checked on a device. No official page confirms that standard Compose animations follow "Remove animations".
