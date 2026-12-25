# Expense Tracker visual design

The app uses the user-supplied Stitch reference screens and app logo from `stitch_finance_app_ui_redesign.zip`.

## Color tokens

| Role | Color | Use |
| --- | --- | --- |
| Forest | `#0C3B2E` | Main spending summary, navigation and primary surfaces |
| Deep forest | `#00241A` | Primary actions |
| Sage | `#6D9773` | Secondary charts and progress |
| Mint | `#C0EEC5` | Selected navigation and positive states |
| Ochre | `#7F5623` | Warm accents |
| Amber | `#FFBA00` | Review reminder marker |
| Pale amber | `#FFDEA6` | Review card background |
| Page | `#F9FAF7` | Screen background |
| Surface | `#FFFFFF` | Transaction and settings cards |
| Text | `#1A1C1B` | Main text |
| Error | `#BA1A1A` | Errors and destructive actions |

The palette and shapes are centralized in `FinanceTheme.kt`. Larger cards use 16 dp corner radii, compact controls use 8 dp, and floating controls use rounded shapes. Text uses Android's system sans family so the app has no remote font dependency.

## Main navigation

Home, budgets, review and analysis appear in the bottom navigation. Settings opens from the gear button. Transaction details and entry screens show a back action.

## App icon

The supplied `app_logo/screen.jpeg` is packaged as a local no-network drawable and used in adaptive launcher icons. App label is Expense Tracker.
