# PesoBudget: implementation plan

Offline-only, single-user Android budgeting app. Kotlin, Jetpack Compose, Material 3, minSdk 26, compile/target SDK 35.

## 1. Stack decisions

| Area | Choice | Reason |
|---|---|---|
| DI | Manual (`AppContainer`) | Allowed by the spec; one less annotation processor |
| Database | Room with KSP | Required |
| Large lists | Paging 3 (`room-paging`) | 10,000+ transactions |
| Dates | `java.time` | Native from API 26 |
| Charts | Vico (bar, trend); Compose `Canvas` (donut) | Vico has no donut/pie chart in its stable Compose API (confirm at build time) |
| Preferences | DataStore | Required |
| Images | Coil | Required |
| Backup format | ZIP containing `manifest.json`, `data.json`, `receipts/` | Single file, SAF-friendly |

Library versions are pinned in `gradle/libs.versions.toml`. Builds are verified by GitHub Actions (`.github/workflows/android.yml`).

## 2. File and package tree

```
settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml, gradlew
README.md
app/
  build.gradle.kts, proguard-rules.pro, schemas/
  src/main/AndroidManifest.xml            (no INTERNET, no notification permissions)
  src/main/res/                           (strings, themes, adaptive icon, FileProvider paths)
  src/main/java/com/pesobudget/app/
    PesoBudgetApp.kt, MainActivity.kt, AppContainer.kt
    domain/
      model/       Enums.kt, TransactionDraft.kt, CsvModels.kt
      money/       Money.kt, WalletBalance.kt
      period/      BudgetPeriod.kt
      usecase/     BudgetMath.kt, TransactionValidation.kt
      csv/         CsvCodec.kt, CsvImportPlanner.kt
    data/
      entity/      one file per entity, Relations.kt
      dao/         WalletDao, CategoryDao, TagDao, TransactionDao, AttachmentDao,
                   BudgetDao, StatsDao, BackupDao
      database/    AppDatabase.kt, Converters.kt
      repository/  Wallet, Category, Transaction, Attachment, Budget, Stats,
                   Preferences, Csv, Backup
    ui/
      nav/         AppNavHost.kt, Destinations.kt, BottomBar.kt
      theme/       Color.kt, Theme.kt, Type.kt
      components/  AmountText, MoneyField, EmptyState, ErrorState, BudgetProgress,
                   Pickers, ConfirmDialog, IconCatalog, DelayedLoading
      screens/     onboarding/ dashboard/ transactions/ addedit/ statistics/
                   settings/{wallets,categories,budgets,appearance,data,about}/
  src/test/java/com/pesobudget/app/       pure unit tests
  src/androidTest/java/com/pesobudget/app/ DAO and backup round-trip tests
```

Each screen folder holds a `Screen.kt`, a `ViewModel.kt` and an immutable `UiState`.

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
| walletId | Long | FK → wallets.id **RESTRICT** |
| toWalletId | Long? | FK → wallets.id **RESTRICT**; TRANSFER only |
| amount | Long | > 0 |
| feeAmount | Long | default 0; 0 unless TRANSFER |
| feePayer | FeePayer | default SOURCE; ignored unless TRANSFER |
| note | String? | |
| createdAt, updatedAt | Long | |

Indices: `dateTime`, `walletId`, `toWalletId`, (`type`, `dateTime`).

### transaction_splits
`id` PK, `transactionId` FK → transactions.id **CASCADE**, `categoryId` FK → categories.id **RESTRICT**, `amount` (> 0), `note?`, `sortOrder`.
Indices: `transactionId`, `categoryId`.

### split_tag_cross_ref
`splitId` FK → transaction_splits.id **CASCADE**, `tagId` FK → tags.id **CASCADE**.
PK (`splitId`, `tagId`). Index: `tagId`.

### attachments
`id` PK, `transactionId` FK → transactions.id **CASCADE**, `localPath` (relative to app files dir), `mimeType`, `createdAt`.
Index: `transactionId`.

### budgets
`id` PK, `categoryId` FK → categories.id **CASCADE**, `amount` (> 0), `periodType`, `periodLengthDays?` (CUSTOM only), `startDate` (epoch day), `isActive`, `createdAt`.
Indices: **unique** (`categoryId`).

Rules enforced in repositories (Room cannot express them): budgets only on EXPENSE categories; a split's tags belong to its category; splits sum to the transaction amount; writes to a transaction, its splits, tags and attachments happen in one database transaction.

## 4. Design decisions where the spec is silent

1. **Balances.** SQL returns six per-wallet aggregates, one per line of the formula. One pure function, `WalletBalance.derive`, combines them.
2. **CSV and initial balances.** The required header has no initial balance or wallet type. Balance parity therefore holds when wallets already exist: *Replace* replaces transactions and their splits only, and keeps wallets, categories and budgets. Wallets missing on import are created as OTHER with a zero initial balance, and the preview says so. Full-fidelity transfer between devices is the job of backup/restore.
3. **CSV Replace and receipts.** CSV carries no receipts, so Replace removes existing ones. The confirmation dialog must say this.
4. **CSV Merge** skips rows identical to existing transactions, counted as a multiset, so re-importing your own export changes nothing while real duplicates survive.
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
- [ ] 5. Wallet management
- [ ] 6. Transaction CRUD with splits, tags, receipts, transfers
- [ ] 7. Transactions list with search and filter
- [ ] 8. Budgets and safe to spend
- [ ] 9. Dashboard
- [ ] 10. Statistics and charts
- [ ] 11. Settings, CSV, backup/restore
- [ ] 12. Empty states, accessibility, edge-to-edge polish

Each milestone ends with `./gradlew assembleDebug`, the test suite, and a commit.
