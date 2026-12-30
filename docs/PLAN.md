# PesoBudget: implementation plan

Offline-only, single-user Android budgeting app. Kotlin, Jetpack Compose, Material 3, minSdk 26, compile/target SDK 35.

## 1. Stack decisions

| Area | Choice | Reason |
|---|---|---|
| DI | Manual (`AppContainer`) | Allowed by the spec; one less annotation processor |
| Database | Room with KSP | Required |
| Large lists | Paging 3 (`room-paging`) | 10,000+ transactions |
| Dates | `java.time` | Native from API 26 |
| Charts | Vico (bar, trend); Compose `Canvas` (donut) | Vico has no donut/pie chart in its stable Compose API |
| Preferences | DataStore | Required |
| Images | Coil | Required |
| Backup format | ZIP containing `backup.json` and `receipts/` | Single file, SAF-friendly |

Library versions are pinned in `gradle/libs.versions.toml`. Builds are verified by GitHub Actions (`.github/workflows/android.yml`).

## 2. Files and packages

One module, `app`, with the layers `domain` (plain Kotlin), `data` (Room, repositories) and
`ui` (Compose). The current package layout, CSV format and backup format are described in
[the README](../README.md). All tests are JVM tests under `app/src/test`.

## 3. Room schema

All money columns are `INTEGER` (Long, centavos). Enums are stored as `TEXT`.

### wallets
| Column | Type | Notes |
|---|---|---|
| id | Long | PK, autogenerate |
| name | String | NOCASE; **unique** |
| type | WalletType | CASH, BANK, E_WALLET, CREDIT, SAVINGS, OTHER |
| initialBalance | Long | editable; may be negative (credit) |
| color | Long | ARGB |
| icon | String | icon key |
| isArchived | Boolean | default false |
| sortOrder | Int | |
| createdAt | Long | epoch millis |

### categories
`id` PK, `name` (NOCASE), `type` (EXPENSE, INCOME), `icon`, `color`, `isArchived`, `sortOrder`.
Indices: unique (`type`, `name`).

### tags
`id` PK, `categoryId` FK → categories.id **CASCADE**, `name` (NOCASE, no `|`).
Indices: unique (`categoryId`, `name`).

### transactions
| Column | Type | Notes |
|---|---|---|
| id | Long | PK |
| type | TransactionType | EXPENSE, INCOME, TRANSFER |
| dateTime | Long | epoch millis |
| walletId | Long? | FK → wallets.id **RESTRICT**; since database version 7 a TRANSFER's source only, NULL for EXPENSE and INCOME (their wallets are on the splits) |
| toWalletId | Long? | FK → wallets.id **RESTRICT**; TRANSFER only |
| amount | Long | > 0 |
| feeAmount | Long | default 0; 0 unless TRANSFER |
| feePayer | FeePayer | default SOURCE; ignored unless TRANSFER |
| note | String? | |
| createdAt, updatedAt | Long | |

Indices: `dateTime`, `walletId`, `toWalletId`, (`type`, `dateTime`).

### transaction_splits
`id` PK, `transactionId` FK → transactions.id **CASCADE**, `categoryId` FK → categories.id **RESTRICT**, `walletId` FK → wallets.id **RESTRICT** (database version 7; the wallet this split's amount leaves or enters; balances are summed over splits), `amount` (> 0), `note?`, `sortOrder`, `excludedFromStatistics` (Boolean, database version 5; default 0; a split hidden from Statistics totals and charts; it was a column of `transactions` in versions 3 and 4).
Indices: `transactionId`, `categoryId`, `walletId`.

### split_tag_cross_ref
`splitId` FK → transaction_splits.id **CASCADE**, `tagId` FK → tags.id **CASCADE**.
PK (`splitId`, `tagId`). Index: `tagId`.

### attachments
`id` PK, `transactionId` FK → transactions.id **CASCADE**, `localPath` (relative to app files dir), `mimeType`, `createdAt`.
Index: `transactionId`.

### budgets
`id` PK, `categoryId` FK → categories.id **CASCADE**, `amount` (> 0), `periodType`, `periodLengthDays?` (CUSTOM only), `startDate` (epoch day), `isActive`, `createdAt`.
Indices: **unique** (`categoryId`).

### custom_totals (database version 4)
`id` PK, `name` (NOCASE, unique, 1–40 characters), `mode` (BY_TYPE or BY_WALLET), `sortOrder`, `isVisible`, `createdAt`, `updatedAt`.

### custom_total_types
`totalId` FK → custom_totals.id **CASCADE**, `walletType`. PK (`totalId`, `walletType`).

### custom_total_wallets
`totalId` FK → custom_totals.id **CASCADE**, `walletId` FK → wallets.id **CASCADE**. PK (`totalId`, `walletId`). Index: `walletId`.

### transaction_presets (database version 6)
`id` PK, `name` (NOCASE, unique, 1–40 characters), `type`, `walletId` FK → wallets.id **RESTRICT**, `toWalletId?` FK → wallets.id **RESTRICT** (transfers only), `amount`, `feeAmount` (default 0), `feePayer` (default SOURCE; both transfers only), `note?`, `sortOrder`, `createdAt`, `updatedAt`.
Indices: **unique** (`name`), `walletId`, `toWalletId`.

### preset_splits
`id` PK, `presetId` FK → transaction_presets.id **CASCADE**, `categoryId` FK → categories.id **RESTRICT**, `walletId` FK → wallets.id **RESTRICT** (database version 7), `amount`, `note?`, `excludedFromStatistics` (default 0), `sortOrder`. Indices: `presetId`, `categoryId`, `walletId`.

### preset_split_tag_cross_ref
`presetSplitId` FK → preset_splits.id **CASCADE**, `tagId` FK → tags.id **CASCADE**. PK (`presetSplitId`, `tagId`). Index: `tagId`.

Rules enforced in repositories (Room cannot express them): a custom total keeps only the rule rows of its own mode, and at least one; a BY_WALLET total does not store archived wallets when saved; budgets only on EXPENSE categories; a split's tags belong to its category; splits sum to the transaction amount; writes to a transaction, its splits, tags and attachments happen in one database transaction; a preset follows the transaction rules (splits sum to the amount, none on a transfer, no destination or fee otherwise), and a wallet or category a preset uses cannot be deleted.

## 4. Design decisions where the spec is silent

1. **Balances.** SQL returns six per-wallet aggregates, one per line of the formula. One pure function, `WalletBalance.derive`, combines them.
2. **CSV and initial balances.** The required header has no initial balance or wallet type. Balance parity therefore holds when wallets already exist: *Replace* replaces transactions and their splits only, and keeps wallets, categories and budgets. Wallets missing on import are created as OTHER with a zero initial balance, and the preview says so. Full-fidelity transfer between devices is the job of backup/restore.
3. **CSV Replace and receipts.** CSV carries no receipts, so Replace removes existing ones. The confirmation dialog must say this.
4. **CSV Merge** skips rows identical to existing transactions, counted as a multiset, so re-importing your own export changes nothing while real duplicates survive. The statistics flag is not part of that identity; rows that agree on it are paired first.
5. **CSV grouping.** There is no transaction id column. A transaction is a run of consecutive rows with the same shared fields whose `split_amount` values add up to `amount`. Split amounts are positive, so the boundary is unambiguous.
6. **Unique names** for wallets and for categories per type, because CSV refers to them by name.
7. **Daily net total** is income minus expense. Transfers and fees are excluded; fees are reported in Statistics.
8. **Budget uniqueness** follows the schema literally: one budget row per category. Trying to add a second one, even if the first is inactive, warns and offers to edit it.
9. **Periods before the anchor** extend the same grid backwards, so "today" always falls in a period.

## 5. Build order

- [x] 1. Scaffold and theme
- [x] 2. Room schema and DAOs
- [x] 3. Repositories and pure money/period functions with tests
- [x] 4. Onboarding
- [x] 5. Wallet management
- [x] 6. Transaction CRUD with splits, tags, receipts, transfers
- [x] 7. Transactions list with search and filter
- [x] 8. Budgets and safe to spend
- [x] 9. Dashboard
- [x] 10. Statistics and charts
- [x] 11. Settings, CSV, backup/restore
- [x] 12. Empty states, accessibility, edge-to-edge polish

Each milestone ends with `./gradlew assembleDebug`, the test suite, and a commit. Lint runs as well from milestone 12.

## 6. Custom totals

Named sums over wallets, chosen by wallet type or by individual wallet.

- [x] A. Data layer: the three tables in database version 4, one derivation over the existing wallet balances, backup version 4
- [x] B. Screens: Settings → Custom totals (list, reorder, editor with live preview), the "My totals" section on the Dashboard below the Safe to spend card and above the budgets

## Dashboard additions

- [x] Compact dashboard, from the top bar or Settings → Appearance, kept across restarts
- [x] A row of wallet cards under the available balance

## 7. Hide from statistics

Rules are described in [the README](../README.md#hide-from-statistics).

- [x] Flag, migration to database version 3, Statistics queries, CSV column, backup version 3 and screens
- [x] Per split: flag moved to `transaction_splits` (database version 5, backup version 5), Statistics, history filter, CSV and restore of older backups; screens unchanged (the editor switch still hides every split)
- [x] Screens: per-split switch and Hide all in the editor, eye-slash on any hidden split, Statistics sheet of hidden splits with per-split Show

## 8. Transaction presets

Rules are described in [the README](../README.md#transaction-presets).

- [x] Data layer: three tables in database version 6, `PresetRepository`, delete blocks for wallets and categories a preset uses, backup version 6 (`presets`)
- [x] Per-split wallets, data layer only: `transaction_splits.walletId` and `preset_splits.walletId` (database version 7, backup version 7), `transactions.walletId` optional, balances, Statistics wallet filter, History wallet filter, CSV and restore of older backups; screens unchanged (the Add screen still has one wallet for every split)
- [x] Per-split wallets, UI: with splits on, the Add/Edit screen shows "Multiple wallets" (or the one wallet) in place of the wallet picker and a wallet picker on each split card (new splits copy the previous split's wallet; archived wallets are not offered, and a split in one blocks saving); History rows show "Bank + Savings" or "Bank +2"; the Statistics wallet filter counts only the splits in the wallet. Transfers keep one source and one destination and no split toggle
- [x] Screens: long press on Add opens the preset sheet, Add pre-fills from a preset (chip, archived hints), Save as preset from Add and History, Load preset… in the Add menu, Settings → Presets (list, reorder, editor)
- [x] Statistics: income by category donut, income trend, and for both income and expense the average per day, largest split and split count. All of them add up visible splits only (`excludedFromStatistics = 0`) in the chosen range and wallet. Read-only: no schema, backup, CSV or balance change
- [x] Statistics analytics: net cash flow diverging bars ("Cash flow"), savings rate and previous-period comparison ("Overview"), and budget health counts ("Budgets", each budget in its own current period). Read-only: no schema, backup, CSV or balance change. The budget chips are not tappable: Statistics has no scroll target on the Dashboard
- [x] History expanded view: a Grouped / Expanded toggle in the top bar (`historyExpanded` in DataStore) lists each split of an expense or income as its own row (a transfer stays one row). Filters and search run per split (`ExpandedQuery`), the day total counts each split once, paging stays on transactions. Tap opens the parent, swipe deletes the parent with undo, the eye-slash is the split's own. No schema, backup, CSV or balance change
- [x] Quick math in money fields: `MoneyExpression` (pure Kotlin parser, exact fractions, half-up to the centavo, cap ₱999,999,999,999.99) and the shared `MoneyField` with an operator row, a live `= ₱…` chip, inline errors and text normalised on focus loss. Every money input uses it (transaction amount, fee, split amount, wallet initial balance, budget amount, History amount filter); validation runs on evaluated values. No schema, backup, CSV or balance change
- [x] Statistics period selector expanded: Yesterday, Last week, Last 7 / 30 days, This / Last quarter, Last year, Choose month and Choose year join the existing options (under a "More periods" chip), weeks start on Monday, relative presets re-resolve from today and fixed picks keep their period. The selection is saved in DataStore (default This month) and the period is worded under the chips (`PeriodLabels`). Previous-period comparison: a fixed pick that is a whole calendar month, quarter or year is compared with the calendar period before it, everything else stays length-matched. Read-only: no schema, backup, CSV or balance change
- [x] Statistics multi-filter: wallet, category (several), tag (several) and type (All / Income only / Expense only) filters below the period, combined with AND and applied to every split-based figure (totals, both donuts, both trends, net cash flow, savings rate, previous period in both windows, hidden count). Chips with a cross and Clear filters, a Filtered total card while any filter is active, an empty state when nothing passes, and the filter saved in DataStore (`stats_filter`). Budget health and the wallet comparison are not filtered. Read-only: no schema, backup, CSV or balance change
- [x] Statistics filter extended: search (History's rules, per split), amount range (split amount, inclusive), anchor transaction (period = anchor date/time to now, picker disabled meanwhile, deleted anchor cleared silently, edits followed), and "Excluded by filter" totals on the Filtered total card (everything visible in the same window minus the filtered figures). All saved in `stats_filter`; Clear filters also resets the period to the default. Read-only: no schema, backup, CSV or balance change
- [x] History and Statistics filters unified: one `TransactionFilter` model (with a `FilterDateRange`: any time / preset / custom / anchor), one SQL builder (`buildFilterQuery`, used by History grouped and expanded and by every Statistics query), one chips composable (`FilterChipsRow`), and a saved copy per tab (`history_filter`, `stats_filter`; the older `stats_filter` line and `stats_range` are read and rewritten). History's filters are now kept across restarts. No schema, backup, CSV or balance change
- [x] Relative time picker: on the Add screen (not when editing), an icon next to the time opens a full-screen picker that sets the date and time N minutes before a chosen transaction (10 / 30 / 60 / custom 0–100000) or halfway between two (half millisecond rounds up). The picker is History's search, `FilterChipsRow` and paged day list over its own throwaway `TransactionFilter`, with read-only rows; a deleted choice is dropped with an error. The result is a plain time with no link to the transactions. No schema, backup, CSV or balance change
- [x] Quick amount buttons (₱50 / 100 / 500 / 1,000) on the Add screen's amount, fee and split amounts (`MoneyField(showQuickAmounts)`; none on wallet balance, budget, filter or preset fields); a tap replaces the text, or follows an operator
- [x] Statistics net worth trend (all wallets incl. archived, range only, `WalletBalance.deriveAt` date cutoff over `derive`, last point = current net worth) and a "By tag" breakdown on the Filtered total card while a category filter is on (per tag, Untagged, biggest first). Read-only: no schema, backup, CSV or balance change
- [x] Recents in pickers: nullable `lastUsedAt` on wallets, categories, tags and presets (Room v8, `MIGRATION_7_8` adds the four columns); stamped only when a transaction is saved (new links on an edit, preset on a new transaction started from it); wallet, category, tag and preset pickers sort by `Recency.order` (newest first, never-used last, then name). Backup and CSV unchanged
- [x] Wallet reconciliation: Reconcile on the wallet edit screen records `actual − derived balance` as one Adjustment income/expense dated today, hidden from Statistics (`ReconciliationRepository`); zero is a no-op; Adjustment categories are created on first use
- [x] Hide balances: in-memory `BalanceVisibility` + eye toggle in the Dashboard top bar masking every displayed amount via `MoneyMask` as `₱••••••`; inputs, dates, counts and percentages stay visible; never persisted
- [x] History calendar view: a third view mode (`HistoryViewMode`: grouped / expanded / calendar, `history_view_mode`, falling back to the old `history_expanded`) shown as a Monday-first month grid with prev / next / Today. Each day shows its net over the History filter (hidden-from-statistics splits count), muted when empty; days outside a filter date range are greyed and disabled; tapping a day lists its rows below, tapping it again closes them; an empty month says "No transactions this month". No schema, backup, CSV or balance change
- [x] Home-screen widget: 2×1 RemoteViews `AppWidgetProvider` "PesoBudget" with Available and Safe to spend (the dashboard's own calls, always unmasked), `goAsync()` with a one-second limit ("Open app to refresh"), "Add your first wallet" with no wallets, tap opens the Dashboard; refreshed every 30 minutes and by `ACTION_WIDGET_REFRESH` from a Room invalidation observer. No permission, schema, backup or CSV change

## Instruction manual

Settings → Instruction manual shows `ManualContent`, a Kotlin list of sections made of paragraphs, bullets and subheadings. It is plain text: no web view, no markup parser, no dependency. `ManualTest` checks that the required section titles are there.

Manual must be updated when a new feature ships.
