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

APKs are written to `app/build/outputs/apk/debug/app-debug.apk` and, after
`./gradlew assembleRelease`, `app/build/outputs/apk/release/app-release.apk`. The GitHub Actions
workflow (`.github/workflows/android.yml`) builds and tests every push and attaches the APKs to
the run as artifacts. With no setup, builds are signed with a temporary debug key; see
[Signing](#signing).

## Signing

Android installs an APK over an installed app, keeping its data, only when both have the same
`applicationId` and the same signing key. Debug and release builds share one `applicationId`
(`com.pesobudget.app`) and one key, so either can update the other. R8 and resource shrinking
are off.

Gradle looks for the key in `keystore.properties` in the project root, or else in the
`ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
`ANDROID_KEY_PASSWORD` environment variables. With neither, it uses the debug keystore of the
machine it runs on. Each CI runner makes a new one, so those APKs **cannot update each other**.
If only some of the four settings are present, the build stops with an error.

> **If the keystore is lost, every future build is effectively a different app.** It cannot
> update the one on your phone: you would have to uninstall, which erases the data, and restore
> a backup. Keep the keystore file and its password in a password manager. Never commit it, and
> never share it or the password with anyone, including in chats, issues or screenshots.

### 1. Create the keystore, once

On your own computer, in a folder **outside** the project, run:

```sh
keytool -genkeypair -v -keystore walletapp.jks -alias walletapp -keyalg RSA -keysize 2048 -validity 10000
```

`keytool` comes with the JDK (Android Studio includes one, in its `jbr/bin` folder). It asks for
a password and a few details about you. Current JDKs use one password for both the keystore and
the key. Now save the file and password in your password manager.

### 2. Add it to GitHub

Turn the keystore into text:

| System | Command |
|---|---|
| macOS | `base64 -i walletapp.jks -o walletapp.jks.b64` |
| Linux | `base64 -w 0 walletapp.jks > walletapp.jks.b64` |
| Windows (PowerShell) | `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\walletapp.jks")) \| Set-Content walletapp.jks.b64` |

In the repository on github.com, open **Settings > Secrets and variables > Actions** and use
**New repository secret** to add these four:

| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | The whole contents of `walletapp.jks.b64` |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password |
| `ANDROID_KEY_ALIAS` | `walletapp` |
| `ANDROID_KEY_PASSWORD` | The key password (the same as the keystore password, unless you set another) |

Then delete `walletapp.jks.b64`. The next run (or **Actions > Android build > Run workflow**)
also builds `release-apk`. Secrets are not passed to pull requests from forks, so those runs
build only a debug APK. Anyone who can push to the repository could write a workflow that uses
the secrets, so be careful whom you give that access.

### Building with your key on your computer

Create `keystore.properties` in the project root. Git ignores it.

```properties
storeFile=/full/path/to/walletapp.jks
storePassword=your keystore password
keyAlias=walletapp
keyPassword=your key password
```

Use forward slashes in the path, also on Windows, and write a backslash in a password as `\\`.

### Check a build's signature

```sh
apksigner verify --print-certs app-release.apk
```

`apksigner` is in the Android SDK's `build-tools` folder. The **certificate SHA-256 digest** must
be the same as in the previous build. Each CI run shows it in the run's summary.
`keytool -list -v -keystore walletapp.jks -alias walletapp` shows your key's fingerprint.

## Updating from an earlier debug build

Debug APKs made before stable signing were each signed with a temporary key that no longer
exists. The **first** install of a build signed with your key cannot update one of them:
Android rejects it with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (on the phone, usually just "App
not installed"). Move your data across once:

1. In the old app, open **Settings > Data > Back up** and save the zip somewhere that survives
   uninstalling, such as Downloads or another device.
2. Uninstall the old app. This erases its data, so check first that the zip is there.
3. Install the new APK: `release-apk` from a GitHub Actions run made after you added the four
   [signing secrets](#signing).
4. Open **Settings > Data > Restore**, pick the zip, then check your wallet balances.

From the second build signed with your key onward, installing updates the app in place and your
data stays. This also holds between its debug and release APKs.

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
- The history list is paged (Paging 3). In the expanded view the pages are still of transactions;
  the matching splits of each page are read as it is loaded (`ExpandedQuery`).
- Charts use Vico; the category donut is drawn on a Compose `Canvas`.

### Package layout (`com.pesobudget.app`)

| Package | Contents |
|---|---|
| (root) | `PesoBudgetApp`, `MainActivity`, `AppContainer` |
| `domain.model` | Enums, drafts, filters, errors, CSV models |
| `domain.money` | `Money` (formatting and parsing), `WalletBalance`, `CustomTotals` |
| `domain.period` | Budget periods and statistics date ranges |
| `domain.usecase` | Budget maths, ledger rules, validation, names, statistics maths |
| `domain.csv` | `CsvCodec`, `CsvImportPlanner` |
| `data.entity`, `data.dao`, `data.database` | Room schema, queries and database |
| `data.repository` | Repositories, receipt storage, CSV and backup |
| `ui.nav` | Routes, navigation graph, bottom bar |
| `ui.theme` | Colours, typography, theme |
| `ui.components` | Shared composables and loading, empty and error states |
| `ui.screens` | `onboarding`, `dashboard`, `addedit`, `history`, `statistics`, `settings` (`wallets`, `categories`, `budgets`, `data`) |
| `widget` | The home-screen widget: provider, views, figures and the update trigger |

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

- **Available** is the total of non-archived wallets that are neither savings nor debt.
- **Savings** is the total of non-archived savings wallets.
- **Total debt** is what the non-archived debt wallets owe together: the negated sum of their
  balances, or zero if that sum is positive (overpaid).
- **Net worth** is the total of all non-archived wallets, so debt lowers it.
- Fees are not expenses and do not use up budgets. Statistics reports them separately.
- **Safe to spend** is available minus what is left in each active budget (never counting an
  overspent budget as less than zero). It can be negative.
- A budget is neutral below 80%, amber from 80%, and red from 100%.

### Time relative to another transaction

On the Add screen only (the button is hidden when editing a saved transaction), the icon next to
the time ("Set time relative to another transaction") opens a full-screen picker over the form.
`RelativeTime` (pure Kotlin) holds the arithmetic.

- **Minutes before:** choose one transaction, then 10, 30 or 60 minutes before it, or Custom…
  (0 to 100000 whole minutes; empty, negative, fractional or too large is an inline error and
  disables "Use this time"). Result: `anchor.dateTime − minutes × 60 000`. 0 gives the anchor's
  own time, and a result in the future is allowed.
- **Between two transactions:** choose two (the same one twice is allowed). Result:
  `floor((first + second + 1) / 2)` in epoch milliseconds, so a half millisecond rounds up.
- The result is shown live as "New time: …"; "Use this time" sets the form's date and time to
  that plain value. Nothing links it to the transactions it came from, so deleting or editing
  them later changes nothing. If a chosen transaction is deleted while the picker is open, its
  selection is dropped with "That transaction was deleted. Pick another." (checked again when
  Use this time is tapped).
- Choosing a transaction is History's search, shared `FilterChipsRow` (without the anchor chip)
  and day-grouped paged list, over a `TransactionFilter` that lives only in the picker and starts
  empty each time. Rows are read-only: tap selects, there is no swipe, menu or eye button.
- No schema, backup, CSV or balance change.

### Quick math in amount fields

Every amount field (`MoneyField`) takes arithmetic as well as a number: `1000+250`,
`(2+3)*4`, `100/3`. The grammar is numbers, `+ - * /`, brackets and unary minus with the usual
precedence; no percent, exponent, functions or variables. `MoneyExpression` (pure Kotlin, a
recursive-descent parser, no script engine) evaluates it exactly as a fraction and rounds once,
at the end, to the nearest centavo, a half centavo going away from zero. A result over
₱999,999,999,999.99 or a division by zero is invalid.

- The field's text is the expression as typed. Forms keep that text and read it with
  `MoneyExpression.centavos`, so the validation rules (amount > 0, fee ≥ 0, splits sum to the
  total) all apply to evaluated values. `Money.parse` stays strict and is what CSV import uses.
- Operator buttons (`+ − × ÷ ( )`) show under the focused field and insert at the cursor. A chip
  `= ₱150.00` appears when the text is an expression. When focus leaves, a valid field's text
  becomes the plain amount, such as `150.00`; invalid text is left, with its error.
- A field takes a sign rule: transaction and split amounts and budgets must be above zero, fees,
  initial balances (the "I owe" switch gives them their sign) and filter amounts cannot be
  negative.
- No schema, backup, CSV or balance change: the stored value is still centavos.

### Quick amounts

`MoneyField(showQuickAmounts = true)` adds a row of ₱50, ₱100, ₱500 and ₱1,000 buttons under the
operator row (both show only while the field is focused). It is on for the Add screen's amount, a
transfer's fee and each split amount; wallet initial balance, budget, filter amounts and the preset
editor (which shares the Add screen's fields but passes `quickAmounts = false`) have none.

- A tap puts the whole number in the field, as if it had been typed alone: no expression, no preview
  chip. The one exception is text that ends in an operator (`+ - * / (`): there the amount is the
  next number, so `250+` then ₱100 gives `250+100`.

### Recents in pickers

`lastUsedAt` (nullable `Long`) on `wallets`, `categories`, `tags` and `transaction_presets`. Saving a
transaction (`TransactionRepository.write`, the only save path) stamps the wallets, categories and
tags it uses; an edit stamps only what it newly brings in (so a changed note does not make anything
recent); saving a new transaction that was started from a preset stamps that preset (the Add screen
keeps the preset id in its saved state and passes it as `TransactionInput.presetId`). Opening a
picker never writes. The wallet (including transfer From/To and split wallets), category, tag and
preset pickers order by `Recency.order`: `lastUsedAt` newest first, never-used last, then name
without regard to case. The selected item keeps its place. Settings lists, filters and Statistics
keep their own orders. Backup JSON and CSV do not carry `lastUsedAt`, so it starts again after a
restore.

### Wallet reconciliation

Settings → Wallets → a wallet → Reconcile asks for the actual balance (an in-screen prompt with a
`MoneyField`, so quick math works). `ReconciliationRepository` computes `actual − derived balance`
with the existing balance calculation and, when it is not zero, saves one ordinary transaction
through `TransactionRepository.save`: income for a positive difference, expense for a negative
one; one split in the "Adjustment" category of that type (created on first use, brought back if
archived), `excludedFromStatistics = true`, dated now, note `Reconciliation: <wallet name>`. No
balance is stored: the wallet's balance is simply right afterwards. A zero difference says
"Already matches" and writes nothing, not even the categories. Rules still apply: income into a
debt wallet or any change in an archived wallet is refused with the usual message.

### Hide balances

An eye in the Dashboard's top bar ("Hide balances" / "Show balances") masks every displayed amount
as `₱••••••`. The state is `BalanceVisibility`, owned by `AppContainer`: in memory only, never in
DataStore or saved state, so a cold start shows balances. `Money.format` and `Money.formatAxis` read
it through `MoneyMask`, so any screen that formats while composing redraws when it flips; the two
chart formatters and the preset summary lines are keyed on or computed from it for the same reason.

- Masked: balances, totals, budget amounts, safe to spend, transaction rows, day totals,
  Statistics figures and chart axes, filter chips, preset summaries, error messages and
  accessibility descriptions of amounts.
- Not masked: text in an input field, `Money.formatVisible` for what is typed (the `= ₱750.00` preview
  and the split allocation line), dates, counts and percentages. CSV and backups use
  `Money.toPlain`, which never masks.
- The Dashboard's old "compact" toggle now uses a fold icon so the two are not both eyes.

### Debt wallets

A wallet of type **Debt** records money you owe, and normally has a negative balance. The app
shows it as `Owe ₱3,000.00`. When you create one, the initial balance is marked as money owed
(you can untick that). Changing the type of a saved wallet does not change the sign of its
balance.

| What happened | Record it as | Effect |
|---|---|---|
| You borrowed money | Transfer from the debt wallet to a cash or bank wallet | Debt and available both rise; net worth is unchanged |
| You paid some back | Transfer into the debt wallet | Debt and available both fall; net worth is unchanged |
| Interest, a charge, or buying on credit | Expense from the debt wallet | Debt rises, net worth falls, and the category's budget is used |

Transfer fees work as on any transfer, and lower net worth. An expense from a debt wallet does
not change available but does use its budget, so safe to spend rises if that budget still had
money left. Income cannot be recorded into a debt wallet.

The older **Credit** type still counts toward available. To treat a card as debt instead,
change that wallet's type to Debt.

## Hide from statistics

An expense or income can be hidden from the *Statistics* screen, for example money that only
passes through, or income that is set aside for one purchase. The switch is in the editor, below the
note. Hidden transactions carry a crossed-out eye in the dashboard and history lists; tapping
it in history shows the transaction in statistics again, with undo. The history filters can
list only hidden or only shown transactions.

Hiding changes what Statistics adds up and nothing else:

| Left out for hidden transactions | Not affected |
|---|---|
| Income, expense and net | Wallet balances, available, savings, debt and net worth |
| Expenses by category | Budgets: a hidden expense still uses its category's budget |
| Spending over time | Safe to spend |
| | History, its day totals and the dashboard figures |
| | The current wallet balances chart |

- The flag belongs to each **split**, not to the transaction. A transaction with two splits can
  have one hidden and one shown: Statistics adds up only the shown splits, so a 50.00 expense
  with 40.00 of it hidden counts as 10.00 of spending, in its own category only.
- **Add/Edit:** without splits there is one *Hide from statistics* switch, as before. With
  splits, each split has its own switch in its card, and *Hide all* / *Show all* sets every
  split at once.
- **History:** a transaction with any hidden split shows the eye-slash mark; tapping it shows
  the whole transaction again, and Undo hides back exactly the splits that were hidden.
- **Statistics:** the *N hidden* chip counts hidden splits, and its sheet lists them one per
  row (date, note, category, split amount, wallet). *Show in statistics* on a row shows that
  split only. If every split in the period is hidden, the empty state offers *Show hidden*.
- Each transaction is hidden on its own. Hiding an income does not hide a related expense.
- A transfer has no splits, so there is nothing on it to hide and transfer fees are always
  counted.
- The history filters list the transactions with at least one hidden split (*Only hidden*) or with
  none (*Only shown*).
- Statistics shows how many splits the chosen period and wallet leave out. If every split of all
  that period's income and expenses is hidden, it says so instead of drawing empty charts.

## Statistics

The Statistics tab reads transactions and changes nothing. It has six sections: *Overview*
(totals, chips for income and for expenses, the savings rate and the comparison with the previous
period), *Cash flow* (net cash flow), *Income* (income by category and the income trend),
*Expense* (expenses by category and the spending trend), *Budgets* (budget health, only with an
active budget) and *Wallet comparison* (current balances). The date range and the filters (wallet,
category, tag, type) apply to all of them except the budgets and the balances.

- **Period selector.** The chips are This week, This month, Last month, Last 3 months, This year
  and Custom range; *More periods* opens the full list (`RangePreset`): Today, Yesterday, Last 7
  days, Last 30 days, This/Last week, This/Last month, Last 3 months, This/Last quarter,
  This/Last year, Choose month, Choose year and Custom range. `RangeSelection.resolve` turns a
  selection into a `DateRange` (start inclusive, end exclusive; `startMillis` and
  `endMillisExclusive` in the device's zone). Weeks start on Monday and quarters are calendar
  quarters. Last 7 days and Last 30 days are rolling windows ending today, today included.
  *Relative* presets are resolved again from today whenever the screen is built (the screen also
  re-reads the date after midnight); *fixed* picks (Custom range, Choose month, Choose year) keep
  the period picked, which is stored as dates (a month or year as its first day).
- The selection is kept in DataStore (`stats_range`, written by `RangeSelection.encode`, read by
  `decode`) and restored at start; an unreadable value is This month, which is also the first
  launch default. `PeriodLabels` words the resolved period
  under the chips ("Today, Dec 19", "Last 7 days (Dec 13 – Dec 19, 2026)", "December 2026",
  "2026").
- Every income and expense figure adds up **splits** and skips the ones hidden from statistics
  (`excludedFromStatistics = 0`). A wallet filter keeps the splits whose own wallet is chosen.
  Transfers have no splits, so they are never income or expense; their fees are reported apart.
- **Avg per day** is the total divided by the days in the range, counting its first and last day,
  rounded to the centavo; it is zero for an empty range. **Largest** is the biggest single visible
  split. The count is of visible splits, not transactions, so an income in two splits counts twice.
- Both trends are bucketed the same way: by day for ranges of up to 62 days, by month beyond.
- The income donut is drawn in greens and blues taken from the theme (`StatsPalette`), not in
  the categories' own colours.
- **Net cash flow** is income minus expense in each trend bucket (the same buckets as the trends),
  drawn as bars above and below a zero line; the card's subtitle is the net of the whole range.
  With every bucket at zero it says "Nothing to show for this range".
- **Savings rate** is `(income - expense) / income`, rounded half up to a whole percent. With no
  income it is "—", never a division by zero. A negative rate is allowed and shown in red.
- **Previous period** is the window of as many days as the range, ending the day before it
  starts (so "This month" is compared with the same number of days before it, not with the
  calendar month), except for a **fixed pick** (a chosen month or year, or a Custom range) that is
  exactly one whole calendar month, quarter or year: that is compared with the calendar period
  before it (December 2026 with November 2026, Q4 with Q3, 2026 with 2025; January with the
  December before). Relative presets and any other custom range stay length-matched. The window is
  worked out by `RangeSelection.previousRange` and handed to `StatsRepository.observe`, which
  falls back to `StatsMath.previousRange` (length-matched) when it is not given one. It is read
  with the same hidden-split and statistics filters. A previous window
  with none of that type shows "No prior data"; a current window of zero against a non-zero
  previous one shows "↓ 100%"; a change under 1% shows "<1%".
- **One filter model** (`TransactionFilter`) is shared by History and Statistics: search text,
  types, wallets, categories, tags, an amount range, a `FilterDateRange` (any time, a preset, a
  custom pair of days, or an anchor transaction until now or a pinned end) and History's hidden
  flag. `isActive` and `effectiveRange(now, zone, firstDayOfWeek, anchorLookup)` live on it, and
  `buildFilterQuery(filter, ignoreDateRange)` (`FilterQuery.kt`) turns it into the SQL of both
  tabs: whole transactions (History grouped), one split at a time (History expanded and every
  Statistics query, `StatsQuery`) and transfers. Each tab keeps its own copy in DataStore
  (`history_filter`, `stats_filter`), so narrowing one never narrows the other; a value saved by
  the older Statistics code (a filter line plus a separate `stats_range`) is read as before and
  rewritten in the new form. `FilterChipsRow` is the shared chips composable (Statistics shows all
  of it; History keeps its Filters sheet for the same filters).
- **Filters** (`TransactionFilter`, in Statistics): a wallet, a set of categories, a set of tags and a type (All,
  Income only, Expense only). Empty sets and All mean no restriction; the filter is *active* when any
  of them restricts. A split counts only when it passes every one (AND): its own wallet, its
  category in the set, **any** of its tags in the set, and its type allowed. Every `StatsDao` query
  is built from the same filter by `StatsQuery`, so totals, both donuts, both trends, net cash flow (and so the savings
  rate), the previous window and the hidden count all follow them; the previous window is read with
  the same filter. Transfer fees have no category, tag or type, so they are added to the totals only
  while no category, tag or type filter is set. The filter is stored in DataStore as one string
  (`stats_filter`, e.g. `w=3;c=1,2;t=4;ty=INCOME;r=THIS_WEEK`, written by `TransactionFilter.encode`,
  an unreadable value is no filter) and ids that no longer exist are dropped when it is used.
  The filter also holds **search text**, an **amount range** and an **anchor transaction**.
  Search is History's: `TransactionQuery.likePattern` / `amountDigits`, a `LIKE ... ESCAPE` on the
  transaction note, the split note, the category, the tag names, the split's wallet name and the
  amount as text, so it is case-insensitive for ASCII only, and it is judged per split as in
  History's Expanded mode. The amount range compares each split's own amount, both bounds
  inclusive. With an anchor the window is `[anchor.dateTime, now]` in milliseconds
  (`StatsWindow.anchored`; the anchor is always inside, the end is re-read every 15 s by
  `TimeSource.nowFlow`, the start follows the transaction through `observeDetails`, and the window
  before is as long and ends at the anchor); a deleted anchor is dropped from the saved filter. The
  period picker is disabled while it is set. Transfer fees are left out while a search or an
  amount range is set. The saved line grows `q=` (URL-encoded), `min=`, `max=`, `a=`.
  `Statistics.excluded` is the visible income, expense and split count of the same window with no
  filter, minus those of the filtered figures (shown muted as "Excluded by filter" on the card).
  The card and Clear filters show for a non-default period as well, and Clear filters resets the
  period to This month along with the filters.
  *By tag*: while a category filter is on, the card ends with the visible splits that pass every
  filter added up per tag (`StatsQuery.tagTotals`, plus `untagged` for splits with none), biggest
  first with "Untagged" among them, `TagBreakdown.of`; "No tags in this view" when no tag appears.
  A split with several tags counts in each line, and income and expense splits add together.
  Budget health and the wallet comparison (balances) ignore every filter, the wallet one too. While
  a filter is active a *Filtered total* card (income, expense, net, matching and hidden counts)
  tops the screen, and when no visible split passes, "No splits match these filters" replaces the
  charts. History has its own saved filter (`history_filter`) and is not narrowed by it.
- **Net worth** (last section): `NetWorth.trend` plots every wallet's balance, archived included,
  at the end of each bucket of the range (days up to 62 days, months beyond; buckets that start
  after now are dropped). Balances come from `WalletBalance.deriveAt`, which keeps the entries
  dated before a cutoff and still calls `derive`: there is no second balance formula. Entries are
  read with `StatsDao.observeLedger*` and added up per segment between buckets. A bucket that
  reaches now has no cutoff, so the last point of a range with today is exactly the balances' net
  worth, even with future-dated transactions. Only the range applies, never the filters
  ("All wallets · range only"). Read-only: no schema, backup, CSV or balance change.
- **Budget health** counts active budgets by `BudgetProgress.level`: under 80% on track, 80% up to
  100% warning, 100% or more over. Each budget is read in its own current period, not the chosen
  range, and, as everywhere in budgets, hidden expenses still count. The chips only show the
  counts: they are not links to the Dashboard.

## Dashboard

The Dashboard shows the available balance, a row of wallet cards, the totals behind it (Savings, Net worth and Total debt), Safe to spend, *My totals*, the active budgets and the latest transactions.

- **Wallet cards** sit under the available balance, one for each wallet that is not archived, in the order of the wallet list. A card shows the name, icon and balance as the wallet list does: a wallet's balance, a savings wallet's balance marked *Savings*, and a debt as `Owe ₱X`. Tapping a card opens the wallet editor, and *See all* at the end opens the wallet list. With no wallet there is no row. Balances are worked out from the transactions each time, not stored.
- **Compact dashboard** keeps only the available balance, the wallet cards and the latest transactions. It leaves out Savings, Net worth, Total debt, Safe to spend, My totals and the budgets. The fold icon in the Dashboard's top bar and the *Compact dashboard* switch in Settings → Appearance are the same setting, which is kept across restarts. It is off by default.

## Home-screen widget

- `BalanceWidgetProvider` (`widget` package) is a classic `AppWidgetProvider` with RemoteViews
  (`res/layout/widget.xml`, `res/xml/widget_info.xml`, 2×1, `updatePeriodMillis` 1800000), labelled
  "PesoBudget" in the manifest. No configuration activity, no permission.
- It shows Available and Safe to spend with the dashboard's own calls: `WalletRepository.observeAll()`
  summarised (`BalanceSummary.available`) and `SafeToSpend.calculate(available, active budgets'
  progress)`. Figures are always shown unmasked (`Money.formatVisible`): hiding balances is in
  memory in the open app and is never kept for the widget.
- The work runs in a coroutine under `goAsync()`. Past one second, or on any error, the widget says
  "Open app to refresh" with a refresh arrow. With no wallet that is not archived it says "Add your
  first wallet". The whole widget opens the app on the dashboard (`MainActivity.EXTRA_DESTINATION`,
  `NEW_TASK | CLEAR_TOP`).
- `WidgetUpdater` observes the Room tables behind the figures (`transactions`,
  `transaction_splits`, `wallets`, `categories`, `budgets`) and, when a widget is placed, sends
  `ACTION_WIDGET_REFRESH` to the provider. Every save, edit, deletion, undo, import, restore,
  reconciliation and settings screen goes through those tables, so none has to remember to call it.

## Custom totals

A custom total is a named sum of wallet balances. It is worked out each time from the same balances the wallet list shows; nothing about it is stored except its name, its rule and its order.

- **Settings → Custom totals** lists every total with its name, current value, a subtitle such as `2 wallets · Bank, Savings` (the wallet names for a by-wallet total, or `no matching wallets`), a switch for showing it on the Dashboard, and a handle to drag it into a new order. Move up and Move down in the row's menu do the same without dragging. Deleting asks for confirmation.
- **Editor:** a name, then *By type* or *Specific wallets*. By type shows how many wallets that are not archived match each type; specific wallets lists the wallets that are not archived, grouped by type, with their balances. A preview of the total sits under the selector. A blank or already used name, and an empty selection, are shown on the screen and block saving.
- **Dashboard → My totals** sits above the budgets, with one card per visible total showing its name, value (negative values in the liability colour) and subtitle. Tapping a card lists the matched wallets with their balances and the sum. The section is hidden when no total is visible. There is no sample data.

- **Name:** trimmed, 1 to 40 characters, and unique ignoring the case of English letters.
- **By type:** adds up every wallet of the chosen types, including wallets created later. Savings and debt wallets are included only when their type is chosen.
- **By wallet:** adds up the wallets chosen one by one. Archived wallets are not stored when saving. A wallet archived afterwards stops counting, but stays in the rule, so it counts again if it is unarchived. Deleting a wallet removes it from the rule.
- A debt wallet that is owed money counts as a negative amount. A rule that matches nothing adds up to zero.
- A total saves only the wallet types or the wallets of its own mode, and needs at least one.
- Hiding transactions from statistics does not change a custom total, because it sums balances.

## Storage

- **Room** (`pesobudget.db`): `wallets`, `categories`, `tags`, `transactions`,
  `transaction_splits`, `split_tag_cross_ref`, `attachments`, `budgets`, `custom_totals` with
  its two rule tables, and `transaction_presets`, `preset_splits`, `preset_split_tag_cross_ref`.
- **DataStore**: theme choice and whether onboarding is finished.
- **Receipts**: private files under `files/receipts/`, with thumbnails in `receipts/thumbs/`.

The database is at version 8. Older databases are upgraded in place: `MIGRATION_1_2` and
`MIGRATION_2_3` (which adds `transactions.excludedFromStatistics`, false for every existing
row) are kept as they were. `MIGRATION_3_4` removes the table that version 2 added for a
feature this app no longer has and adds the three custom totals tables. `MIGRATION_4_5` moves
the hide-from-statistics flag down to `transaction_splits.excludedFromStatistics`: every split
gets the value its transaction had, and `transactions` is rebuilt without the column, keeping
its rows, ids, indices and foreign keys. `MIGRATION_5_6` only adds the three transaction preset
tables and their indices. `MIGRATION_6_7` gives each split its own wallet: `transaction_splits.walletId`
and `preset_splits.walletId` start as the wallet of the transaction or preset the split belongs
to, so no balance or statistic changes; `transactions.walletId` becomes optional and is cleared
on expenses and income (a transfer keeps its source). `transactions`, `transaction_splits` and
`preset_splits` are rebuilt for that, keeping their rows, ids, indices and receipts. An older build cannot open an upgraded database, so back up
before installing a newer build if you may want to go back. `MIGRATION_7_8` only adds the
nullable `lastUsedAt` column to `wallets`, `categories`, `tags` and `transaction_presets`.

A build writes its schema to `app/schemas/`. Commit that file, then for any later change raise
the version and add a migration. There is no destructive fallback.

## Transaction presets

Presets are saved templates for a transaction: a name, a type, a wallet, an amount and a note,
plus a destination, fee and fee payer for a transfer, or splits for anything else.

**Using a preset.** A long press on the middle Add button opens a sheet of presets in their
saved order; each row shows its name, an icon for its type and a line such as
`Expense · ₱5,000.00 · Bank → Rent`, `Transfer · ₱5,000.00 · Bank → Savings · fee ₱0.00` or
`Split expense · ₱5,000.00 · Bank → 2 categories`. A tap on the button still opens a blank Add
screen. Tapping a preset opens Add Transaction pre-filled: type, wallets, amount, fee and who
pays it, note and every split with its category, amount, note, tags and hide flag. The date is
now. A chip, *From preset: <name>*, can be removed without clearing any field. A wallet or
category the preset uses that has since been archived is left empty, with a hint such as
`Wallet 'Bank' is archived — choose another`; it is never replaced for you. Save runs the usual
checks. With no presets the sheet says *No presets yet* and offers *Create preset*, which opens
Settings → Presets. *Load preset…* in the Add screen's overflow menu (shown when adding, not
editing) opens the same sheet, for anyone who cannot long press.

**Saving one.** *Save as preset* in the Add screen's overflow menu asks for a name, starting from
the note or the first category, and stores the form as it is without saving the transaction. In
History, *Save as preset* in a row's long-press menu copies the whole transaction, with splits,
tags and hide flags. Either shows *Preset saved*. The name prompt is drawn inside the screen
rather than in a dialog window.

**Settings → Presets** lists them with a drag handle (or *Move up* and *Move down* in the row's
menu) for the order, and *Edit* and *Delete* (after a confirmation) in the row menu. The editor
has the same fields as the Add screen, split editor, per-split wallet and per-split hide switch included, without
the date and receipts, and a name at the top. It keeps an archived wallet or category so that the
preset can be corrected.

- A preset's name is trimmed, 1 to 40 characters, and unique ignoring case (English letters).
- An expense or income preset has at least one split, and its split amounts add up to its amount,
  as for a transaction. Each split keeps its category, amount, note, tags and its own
  *hide from statistics* flag. A transfer preset has no splits. A preset that is not a transfer
  stores no destination and no fee.
- A wallet or category that a preset uses cannot be deleted: the repository refuses with
  `Used by preset '<name>'`. Deleting a category that has transactions is still refused as
  before. The app has no screen that deletes a wallet (a wallet is archived instead), so
  `WalletRepository.delete` is there for the rule: it also refuses a wallet that has transactions.
- `PresetRepository` offers `listPresets` (in sort order), `createPreset`, `updatePreset`,
  `deletePreset`, `reorderPresets` and `saveTransactionAsPreset(transactionId, name)`, which
  copies a transaction without its date. There is no "create a transaction from a preset"
  method: a screen builds a transaction from the preset and saves it the usual way. Deleting a
  preset never changes a transaction.
- Presets are part of backups (version 6) and restore exactly. CSV is unchanged.

## CSV format

*Settings > Data* exports and imports transactions.

- UTF-8 (a byte order mark is accepted), comma separated, RFC 4180 quoting. Export ends lines
  with CRLF. Import accepts files up to 50 MB.
- The first row must be this header (case and surrounding spaces are ignored):

```
date,time,type,wallet,to_wallet,amount,fee,fee_payer,category,split_amount,split_note,tags,note,excluded_from_stats
```

  The last column may be left out of both the header and the rows, as in files from earlier
  builds; every split is then shown in statistics.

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
| `excluded_from_stats` | The split's own flag: `1`, `0`, `true`, `false` or blank (false). Export writes `1` or `0`. Anything else is an invalid row. A transfer has no splits, so it is never hidden, whatever it says |

An expense or income has one row per split. The rows of a split transaction are consecutive,
repeat the same `date`, `time`, `type`, `wallet`, `amount` and `note`, and their `split_amount`
values add up to `amount`. `excluded_from_stats` is the one column that may differ between the
rows of a split transaction. A transfer is one
row with the four category and split columns empty.

```
date,time,type,wallet,to_wallet,amount,fee,fee_payer,category,split_amount,split_note,tags,note,excluded_from_stats
2026-01-15,12:30:00,EXPENSE,Cash,,500.00,,,Food,350.00,,Lunch|Work,Team meal,0
2026-01-15,12:30:00,EXPENSE,Cash,,500.00,,,Transport,150.00,Taxi back,,Team meal,0
2026-01-16,09:00:00,INCOME,Bank,,25000.00,,,Salary,25000.00,,,,1
2026-01-17,18:05:00,TRANSFER,Bank,Cash,1000.00,15.00,SOURCE,,,,,ATM withdrawal,0
```

**Import.** A preview comes first. Any invalid row is listed with its line number and nothing
is imported until the file is fixed. Names are limited to 60 characters; notes are trimmed.

- **Merge** adds only transactions that are not already there. Duplicates are counted: if the
  device has one copy and the file has two, one is added. Names match ignoring ASCII case.
  A difference in `excluded_from_stats` alone does not make a new transaction, and the one on
  the device keeps its setting.
- **Replace** removes all transactions and their receipts, then adds the file's. Wallets,
  categories, tags and budgets stay.
- Missing wallets are created as type *Other* with a zero initial balance; missing categories
  and tags are created. An archived wallet left with a non-zero balance is unarchived.
- Wallet types are not in the file, so import takes each row as written, whatever the type of
  the wallet it names. Change a newly created wallet's type afterwards if it is savings or
  debt.

CSV holds no initial balances, wallet types, budgets or receipts. Exporting and importing
gives identical balances when the wallets already exist with the same initial balances. To
move everything to another device, use a backup.

## Backup format

A backup is a zip file:

```
backup.json
receipts/<file name>      one entry per receipt image
```

`backup.json` holds `format` (`"pesobudget-backup"`), `version` (`7`), `createdAt`, and one
array per table:

| Array | Fields |
|---|---|
| `wallets` | `id`, `name`, `type`, `initialBalance`, `color`, `icon`, `isArchived`, `sortOrder`, `createdAt` |
| `categories` | `id`, `name`, `type`, `icon`, `color`, `isArchived`, `sortOrder` |
| `tags` | `id`, `categoryId`, `name` |
| `transactions` | `id`, `type`, `dateTime`, `walletId` (a transfer's source; `null` for an expense or income), `toWalletId`, `amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, `updatedAt` |
| `splits` | `id`, `transactionId`, `categoryId`, `walletId`, `amount`, `note`, `sortOrder`, `excludedFromStatistics` |
| `splitTags` | `splitId`, `tagId` |
| `attachments` | `id`, `transactionId`, `localPath`, `mimeType`, `createdAt` |
| `budgets` | `id`, `categoryId`, `amount`, `periodType`, `periodLengthDays`, `startDate`, `isActive`, `createdAt` |
| `customTotals` | `id`, `name`, `mode`, `sortOrder`, `isVisible`, `createdAt`, `updatedAt`, `types` (wallet type names), `walletIds` |
| `presets` | `id`, `name`, `type`, `walletId`, `toWalletId`, `amount`, `feeAmount`, `feePayer`, `note`, `sortOrder`, `createdAt`, `updatedAt`, and `splits`: each with `id`, `categoryId`, `walletId`, `amount`, `note`, `excludedFromStatistics`, `sortOrder` and `tags` (tag ids) |

Restoring a version 6 or older backup gives every split the wallet its transaction had (every
preset split, its preset's), and clears the transaction's. Money is in centavos, timestamps are epoch milliseconds, `startDate` is `yyyy-MM-dd`, colours
are ARGB integers, enums are their names, and absent values are `null`. `localPath` equals the
zip entry name. Thumbnails are rebuilt on restore; preferences are not included. Backups are
not encrypted.

A wallet's `type` is `CASH`, `BANK`, `E_WALLET`, `CREDIT`, `SAVINGS`, `DEBT` or `OTHER`.
Version 1 and 2 backups restore with every split shown in statistics. Version 3 and 4 backups
carry the flag on each transaction; restoring one gives every split of that transaction the same
value (a transfer has no splits). Backups of
versions 1 to 3 restore with no custom totals and give the same balances as before. Backups of
versions 1 to 5 restore with no presets. Arrays in a version 2 document that this
build does not know are ignored. A build cannot restore a backup of a newer version than its
own.

**Restore** replaces all data. The archive is unpacked to a scratch folder and fully checked
(references, split sums, names, entry names) before anything changes. The database is then
replaced in one transaction, and existing receipt files are only changed after it commits.

## Behaviour worth knowing

- Wallet names are unique, as are category names within a type, because CSV refers to them by
  name. A category has at most one budget.
- Spending from a savings or debt wallet asks for confirmation once; editing that expense
  later does not ask again unless it moves to another such wallet.
- Debt wallets are not offered for income. Income recorded in a wallet before it became a debt
  wallet stays, and can still be edited.
- A new transaction never starts with a debt wallet already chosen.
- A wallet can be archived only at a zero balance; for a balance,
  the app offers a pre-filled transfer. Edits or deletions that would change an archived
  wallet's balance are blocked.
- Archived wallets are hidden from pickers and filters; history still shows them, muted.
- History has three view modes, `HistoryViewMode` (grouped, expanded, calendar; default grouped),
  kept in the string key `history_view_mode`. A DataStore key cannot change type, so the older
  boolean `history_expanded` stays: it is the fallback when the new key was never written and it
  remembers the list mode the calendar returns to (`historyExpanded` is that list mode).
- The calendar replaces the list with a month grid (Monday first). Day nets come from
  `observeExpandedDailyNet` over the History filter, so they count each split once, include
  splits hidden from statistics, and give a transfer-only day a net of 0. A day without a matching
  transaction has no entry and shows nothing. A date range in the filter greys out and disables
  the days outside it. The picked day's rows are a second paged query over the same filter with
  the date range replaced by that day, drawn with the grouped view's row. Month and picked day
  live in the `SavedStateHandle`; moving to another month drops the picked day.
- History has a grouped and an expanded view (`historyExpanded` in DataStore, default grouped).
  Expanded lists one row per split of an expense or income, newest first and in the order the
  splits were entered, and no row for the transaction; a transfer is one row. Every filter and
  the search apply to one split at a time (category, wallet, tag and the hide flag are the
  split's, the amount range is the split's amount, and the search also covers the parent's
  note), so a filter that matches one split of a transaction lists only that row. Category, tag
  and *Only hidden* leave transfers out. A row is the same row as in the grouped view, built
  from the transaction with only that split in it; a split of a transaction with several is
  titled "Category · note". Tapping opens the parent, swiping deletes the parent (with undo),
  and the eye-slash button shows that split alone in statistics again.
- A day's total in history is income minus expense for the transactions shown. Transfers and
  fees are left out.
- Search ignores case for English letters only (SQLite): `ñ` does not match `Ñ`.

## Tests

All tests run on the JVM (`app/src/test`); no device is needed.

| Folder | Covers |
|---|---|
| `domain` | Balances with both fee payers, totals including debt, budget periods and thresholds, safe to spend, split validation, CSV round trip |
| `data` | Room queries, search and filters, repositories, debt wallets, hiding from statistics, custom totals, transaction presets, the upgrades from database versions 1 to 5, CSV and backup round trips, restoring version 1 to 5 backups (Robolectric) |
| `ui` | The real app driven through its screens, accessibility names and touch targets, large text (Robolectric, Android 14) |
