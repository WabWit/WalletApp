# PesoBudget

An offline, single-user Android budgeting app for Philippine pesos. Kotlin, Jetpack Compose,
Material 3. minSdk 26, compile and target SDK 35. Dark theme by default.

No accounts, sync, analytics or notifications. The app requests no network or notification
permission: the manifest removes `INTERNET`, `ACCESS_NETWORK_STATE` and `POST_NOTIFICATIONS`
in case a library merges them in, and CI fails if the APK asks for any of them. A new install
is empty.

## Build

Needs JDK 17 and Android SDK 35. Open the folder in Android Studio (2024.2.1 or newer) and
sync, or run:

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The GitHub Actions
workflow (`.github/workflows/android.yml`) runs the same tasks on every push and attaches the
APK to the run as the `debug-apk` artifact.

> **Back up before installing a newer build from CI.** A debug APK is signed with a key held
> by the machine that built it, and each CI runner creates its own. Android will not install
> an APK over one signed with a different key, so you would have to uninstall first, which
> erases the app's data. Use *Settings > Data > Back up*, then restore afterwards. Builds made
> on one computer keep one key. No release signing is configured.

## Architecture

One Gradle module, `app`, in three layers:

```
ui      Compose screens and ViewModels (StateFlow)
data    repositories over Room, DataStore and private files
domain  plain Kotlin with no Android imports: money, periods, rules, CSV
```

- Screens read Room `Flow`s, so a saved change reaches balances, budgets, safe to spend and
  charts without any manual refresh.
- All writes go through repositories, which return `Outcome` or a typed `AppError`. A write
  that touches several tables runs in one database transaction.
- Dependency injection is manual: `AppContainer` owns one instance of everything.
- The history list is paged (Paging 3).
- Charts use Vico; the category donut is drawn on a Compose `Canvas`.

### Package layout (`com.pesobudget.app`)

| Package | Contents |
|---|---|
| (root) | `PesoBudgetApp`, `MainActivity`, `AppContainer` |
| `domain.model` | Enums, drafts, filters, errors, CSV models |
| `domain.money` | `Money` (formatting and parsing), `WalletBalance` |
| `domain.period` | Budget periods and statistics date ranges |
| `domain.usecase` | Budget maths, ledger rules, validation, names, statistics maths |
| `domain.csv` | `CsvCodec`, `CsvImportPlanner` |
| `data.entity`, `data.dao`, `data.database` | Room schema, queries and database |
| `data.repository` | Repositories, receipt storage, CSV and backup |
| `ui.nav` | Routes, navigation graph, bottom bar |
| `ui.theme` | Colours, typography, theme |
| `ui.components` | Shared composables and loading, empty and error states |
| `ui.screens` | `onboarding`, `dashboard`, `addedit`, `history`, `statistics`, `settings` (`wallets`, `categories`, `budgets`, `data`) |

## Money rules

Every amount is a `Long` in centavos. Balances are never stored. `WalletDao` computes six SQL
sums per wallet and `WalletBalance.derive`, the only place they are combined, applies:

```
initial balance
+ income
- expense
- (amount + fee) of transfers out where the SOURCE pays the fee
- amount of transfers out where the DESTINATION pays the fee
+ amount of transfers in
- fee of transfers in where the DESTINATION pays the fee
```

- **Available** is the total of non-archived wallets that are not savings. **Savings** is the
  total of non-archived savings wallets. **Net worth** is both.
- Fees are not expenses and do not use up budgets. Statistics reports them separately.
- **Safe to spend** is available minus what is left in each active budget (never counting an
  overspent budget as less than zero). It can be negative.
- A budget is neutral below 80%, amber from 80%, and red from 100%.

## Storage

- **Room** (`pesobudget.db`): `wallets`, `categories`, `tags`, `transactions`,
  `transaction_splits`, `split_tag_cross_ref`, `attachments`, `budgets`.
- **DataStore**: theme choice and whether onboarding is finished.
- **Receipts**: private files under `files/receipts/`, with thumbnails in `receipts/thumbs/`.

The database is at version 1. A build writes its schema to `app/schemas/`; commit that file
before changing the schema, then raise the version and add a migration. There is no
destructive fallback.

## CSV format

*Settings > Data* exports and imports transactions.

- UTF-8 (a byte order mark is accepted), comma separated, RFC 4180 quoting. Export ends lines
  with CRLF. Import accepts files up to 50 MB.
- The first row must be this header (case and surrounding spaces are ignored):

```
date,time,type,wallet,to_wallet,amount,fee,fee_payer,category,split_amount,split_note,tags,note
```

| Column | Meaning |
|---|---|
| `date` | `2026-01-31` |
| `time` | `14:30` or `14:30:00`, local time |
| `type` | `EXPENSE`, `INCOME` or `TRANSFER` |
| `wallet` | Wallet name; the source of a transfer |
| `to_wallet` | Transfers only: the destination |
| `amount` | Whole transaction amount, above zero, at most 2 decimals, e.g. `1234.50` |
| `fee` | Transfers only; blank means 0 |
| `fee_payer` | Transfers only: `SOURCE` or `DESTINATION`; blank means `SOURCE` |
| `category` | Required for expense and income |
| `split_amount` | Required for expense and income: this row's share of `amount` |
| `split_note` | Optional |
| `tags` | Optional, separated by `\|`; they belong to the row's category |
| `note` | Optional transaction note |

An expense or income has one row per split. The rows of a split transaction are consecutive,
repeat the same `date`, `time`, `type`, `wallet`, `amount` and `note`, and their
`split_amount` values add up to `amount`. A transfer is one row with the four category and
split columns empty.

```
date,time,type,wallet,to_wallet,amount,fee,fee_payer,category,split_amount,split_note,tags,note
2026-01-15,12:30:00,EXPENSE,Cash,,500.00,,,Food,350.00,,Lunch|Work,Team meal
2026-01-15,12:30:00,EXPENSE,Cash,,500.00,,,Transport,150.00,Taxi back,,Team meal
2026-01-16,09:00:00,INCOME,Bank,,25000.00,,,Salary,25000.00,,,
2026-01-17,18:05:00,TRANSFER,Bank,Cash,1000.00,15.00,SOURCE,,,,,ATM withdrawal
```

**Import.** A preview comes first. Any invalid row is listed with its line number and nothing
is imported until the file is fixed. Names are limited to 60 characters; notes are trimmed.

- **Merge** adds only transactions that are not already there. Duplicates are counted: if the
  device has one copy and the file has two, one is added. Names match ignoring ASCII case.
- **Replace** removes all transactions and their receipts, then adds the file's. Wallets,
  categories, tags and budgets stay.
- Missing wallets are created as type *Other* with a zero initial balance; missing categories
  and tags are created. An archived wallet left with a non-zero balance is unarchived.

CSV holds no initial balances, wallet types, budgets or receipts. Exporting and importing
gives identical balances when the wallets already exist with the same initial balances. To
move everything to another device, use a backup.

## Backup format

A backup is a zip file:

```
backup.json
receipts/<file name>      one entry per receipt image
```

`backup.json` holds `format` (`"pesobudget-backup"`), `version` (`1`), `createdAt`, and one
array per table:

| Array | Fields |
|---|---|
| `wallets` | `id`, `name`, `type`, `initialBalance`, `color`, `icon`, `isArchived`, `sortOrder`, `createdAt` |
| `categories` | `id`, `name`, `type`, `icon`, `color`, `isArchived`, `sortOrder` |
| `tags` | `id`, `categoryId`, `name` |
| `transactions` | `id`, `type`, `dateTime`, `walletId`, `toWalletId`, `amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, `updatedAt` |
| `splits` | `id`, `transactionId`, `categoryId`, `amount`, `note`, `sortOrder` |
| `splitTags` | `splitId`, `tagId` |
| `attachments` | `id`, `transactionId`, `localPath`, `mimeType`, `createdAt` |
| `budgets` | `id`, `categoryId`, `amount`, `periodType`, `periodLengthDays`, `startDate`, `isActive`, `createdAt` |

Money is in centavos, timestamps are epoch milliseconds, `startDate` is `yyyy-MM-dd`, colours
are ARGB integers, enums are their names, and absent values are `null`. `localPath` equals the
zip entry name. Thumbnails are rebuilt on restore; preferences are not included. Backups are
not encrypted.

**Restore** replaces all data. The archive is unpacked to a scratch folder and fully checked
(references, split sums, names, entry names) before anything changes. The database is then
replaced in one transaction, and existing receipt files are only changed after it commits.

## Behaviour worth knowing

- Wallet names are unique, as are category names within a type, because CSV refers to them by
  name. A category has at most one budget.
- Spending from a savings wallet asks for confirmation once; editing that expense later does
  not ask again unless it moves to another savings wallet.
- A wallet can be archived only at a zero balance; the app offers a pre-filled transfer. Edits
  or deletions that would change an archived wallet's balance are blocked.
- Archived wallets are hidden from pickers and filters; history still shows them, muted.
- A day's total in history is income minus expense for the transactions shown. Transfers and
  fees are left out.
- Search ignores case for English letters only (SQLite): `ñ` does not match `Ñ`.

## Tests

All tests run on the JVM (`app/src/test`); no device is needed.

| Folder | Covers |
|---|---|
| `domain` | Balances with both fee payers, totals, budget periods and thresholds, safe to spend, split validation, CSV round trip |
| `data` | Room queries, search and filters, repositories, CSV and backup round trips (Robolectric) |
| `ui` | The real app driven through its screens, accessibility names and touch targets, large text (Robolectric, Android 14) |
