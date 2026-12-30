package com.pesobudget.app.ui.screens.settings.manual

/** One piece of a manual section. */
sealed interface ManualBlock {
    data class Paragraph(val text: String) : ManualBlock

    data class Bullet(val text: String) : ManualBlock

    data class Subheading(val text: String) : ManualBlock
}

/** A titled part of the manual. */
data class ManualSection(val title: String, val blocks: List<ManualBlock>)

private fun section(title: String, build: Builder.() -> Unit) =
    ManualSection(title, Builder().apply(build).blocks)

private class Builder {
    val blocks = mutableListOf<ManualBlock>()

    fun p(text: String) {
        blocks += ManualBlock.Paragraph(text)
    }

    fun bullet(text: String) {
        blocks += ManualBlock.Bullet(text)
    }

    fun sub(text: String) {
        blocks += ManualBlock.Subheading(text)
    }
}

/**
 * The text of the Instruction manual, in the order it is shown. It has a section for every
 * feature of the app, so a feature that ships needs its section here (see docs/PLAN.md).
 */
object ManualContent {
    val sections: List<ManualSection> = listOf(
        section("Getting started") {
            p(
                "The first time you open PesoBudget it offers a short setup: how the app works, " +
                    "your first wallet and the categories you want. Nothing is created until you " +
                    "confirm it, and Skip leaves everything for later. There is no sample data.",
            )
            p(
                "The app opens in dark mode. Settings → Appearance changes the theme and has a " +
                    "Compact dashboard switch (also the fold icon in the Dashboard's top bar).",
            )
            sub("The main screens")
            bullet(
                "Dashboard: your available balance, a card for each wallet, savings, net " +
                    "worth, total debt, safe to spend, your custom totals, budgets and the " +
                    "latest transactions.",
            )
            bullet(
                "Hide balances: the eye in the Dashboard's top bar replaces every amount in " +
                    "the app with ₱•••••• until you tap it again. Amounts you are typing, and " +
                    "dates, counts and percentages, stay visible. It is not saved: the app " +
                    "starts with balances showing.",
            )
            bullet("History: every transaction, with search and filters, as a list or a calendar.")
            bullet("Statistics: income, spending and charts for a period.")
            bullet(
                "Home-screen widget: add PesoBudget from your launcher's widgets for your " +
                    "available balance and safe to spend at a glance. It always shows the real " +
                    "figures, whether or not balances are hidden in the app. It updates when " +
                    "your data changes and every 30 minutes, and tapping it opens the " +
                    "Dashboard. If the figures cannot be read at once it says Open app to " +
                    "refresh, and with no wallet yet it says Add your first wallet.",
            )
            bullet("Settings: wallets, categories, budgets, presets, custom totals, data and this manual.")
            bullet(
                "The round + button in the middle adds a transaction. Pressing and holding it " +
                    "opens your presets.",
            )
        },
        section("Wallets") {
            p(
                "A wallet is any place that holds money. The types are Cash, Bank, E-wallet, " +
                    "Credit, Savings, Debt and Other. Add and arrange them in Settings → Wallets.",
            )
            bullet(
                "The initial balance is what the wallet held when you started. It can be " +
                    "negative.",
            )
            bullet(
                "A balance is worked out from the initial balance and your transactions every " +
                    "time. It is never stored, so it cannot drift out of step.",
            )
            bullet(
                "Available is the total of your wallets that are not savings or debt. Savings " +
                    "wallets are totalled separately, and net worth counts every wallet.",
            )
            bullet(
                "A wallet can be archived only when its balance is exactly zero. The app offers " +
                    "a transfer to bring the balance to zero first. Archived wallets leave the " +
                    "pickers, and History still shows their transactions, muted.",
            )
            bullet(
                "Reconcile: when the wallet holds a different amount than the app shows, " +
                    "open it in Settings, tap Reconcile and enter what you really have. The " +
                    "difference is recorded as one transaction dated today, an income or " +
                    "expense in a category called Adjustment (made the first time you need " +
                    "it). It changes the balance and budgets like any transaction, but it is " +
                    "left out of Statistics and carries the crossed eye in History. If the " +
                    "amounts already match, nothing is recorded.",
            )
            sub("Debt wallets")
            p(
                "A Debt wallet records money you owe. It normally has a negative balance and is " +
                    "shown as Owe ₱3,000.00. When you create one, the initial balance is marked " +
                    "as money owed.",
            )
            bullet(
                "Borrowed money: make a transfer FROM the debt wallet to the wallet that " +
                    "received the cash. Debt and available both go up.",
            )
            bullet(
                "Paying back: make a transfer TO the debt wallet. Debt and available both go " +
                    "down.",
            )
            bullet(
                "Interest, a charge or buying on credit: record an expense from the debt " +
                    "wallet. Your debt rises and the category's budget is used.",
            )
            bullet(
                "Spending from a debt wallet, or from a savings wallet, asks you to confirm " +
                    "once. Income cannot be recorded into a debt wallet.",
            )
        },
        section("Categories and tags") {
            p(
                "Every expense and income belongs to a category. Settings → Categories lists " +
                    "the expense and income categories, each with an icon and a colour.",
            )
            bullet(
                "Tags belong to one category. Pick the category first, then tap the tags " +
                    "offered for it. A tag is not shared between categories.",
            )
            bullet("A name is unique within its type, ignoring capitals.")
            bullet(
                "A category that has transactions cannot be deleted. Archive it instead: it " +
                    "disappears from the pickers and keeps its history.",
            )
            bullet("Each expense category can have one budget.")
        },
        section("Transactions") {
            p(
                "Tap + to add a transaction. Choose Expense, Income or Transfer, then fill in " +
                    "the amount, the wallet, the category and, if you like, a note.",
            )
            bullet(
                "Quick math: every amount field, including fees, split amounts, a wallet's " +
                    "initial balance, a budget and the History amount filter, takes a sum such " +
                    "as 1000+250 or (120+80)*3. Use + - × ÷ and brackets, from the buttons " +
                    "under the field while it is selected. A chip shows what it comes to; " +
                    "that amount is what gets saved, rounded to the nearest centavo, and the " +
                    "field shows it once you move on.",
            )
            bullet(
                "Quick amounts: while the amount, a transfer's fee or a split amount is " +
                    "selected, buttons for ₱50, ₱100, ₱500 and ₱1,000 sit under the operators. " +
                    "Tapping one puts that number in the field in place of what was there; " +
                    "straight after an operator, as in 250+, it is the next number instead, " +
                    "giving 250+100.",
            )
            bullet(
                "Recent first: the wallet, category, tag and preset lists on the Add screen " +
                    "show what you used most recently at the top, then everything you have " +
                    "not used yet, A to Z. Only saving a transaction counts as using; " +
                    "opening a list or choosing something does not move it.",
            )
            bullet("The date and time start at now. Change them for something that happened earlier.")
            bullet(
                "Set the time from another transaction: on a new transaction, the clock-arrow " +
                    "button beside the time opens Relative time. Minutes before: choose a " +
                    "transaction, then 10, 30 or 60 minutes before it, or Custom… (0 to 100000 " +
                    "minutes). Between two transactions: choose two, and the time is halfway " +
                    "between them (the same one twice gives its own time). The new time shows " +
                    "as you choose; Use this time puts it in the date and time fields, where " +
                    "you can still change it. Choosing a transaction works like History: search, " +
                    "filters and the same list, starting with no filter each time. Only the " +
                    "time is copied; nothing links the new transaction to the others. It is not " +
                    "offered when editing a saved transaction.",
            )
            bullet("An expense lowers a wallet, and an income raises it.")
            bullet("The note is free text. History search finds it.")
            bullet(
                "Receipts: add photos with Camera or Gallery. They are kept inside the app, " +
                    "shown when you open the transaction and included in backups.",
            )
            bullet(
                "A new transaction never starts with a debt wallet chosen, and debt wallets " +
                    "are not offered for income.",
            )
            bullet("Tap a transaction in History to edit it. Balances update at once.")
        },
        section("Transfers and fees") {
            p(
                "A transfer moves money between two of your wallets. It is not an income or an " +
                    "expense, so it uses no budget and does not change your net worth, apart " +
                    "from its fee.",
            )
            bullet("Choose the wallet it comes from, the wallet it goes to and the amount.")
            bullet(
                "An optional fee can be added. The fee payer switch says who pays it: Source " +
                    "takes the fee from the source wallet on top of the amount, and Destination " +
                    "takes it out of what arrives.",
            )
            bullet(
                "Fees are not expenses and never use up a budget. Statistics adds them up " +
                    "separately.",
            )
            bullet(
                "Before you save, Balances after saving shows both wallets as they will be.",
            )
            bullet("A transfer has one source and one destination. It cannot be split.")
        },
        section("Split transactions") {
            p(
                "Use Split into categories on an expense or income that covers more than one " +
                    "thing, such as one shop bill for food and household items, or one payment " +
                    "that lands in two wallets.",
            )
            bullet(
                "Each split has its own amount, category, tags, note, wallet and Hide from " +
                    "statistics switch.",
            )
            bullet(
                "The splits must add up to the total. The screen shows how much is left to " +
                    "allocate, and Save stays off until it is zero.",
            )
            bullet(
                "Each split can use a different wallet: for example an income of 8,000 can put " +
                    "6,000 in Bank and 2,000 in Savings. A new split starts in the wallet of the " +
                    "split before it. The wallet at the top then reads Multiple wallets.",
            )
            bullet(
                "A split cannot be saved while its wallet is archived. Choose another wallet.",
            )
            bullet(
                "Stop splitting goes back to one line and keeps the first split's category, " +
                    "tags, note and wallet.",
            )
            bullet(
                "Transfers cannot be split across wallets: they always have one source and one " +
                    "destination.",
            )
        },
        section("Hide from statistics") {
            p(
                "Hide a split from statistics when it should not count as everyday income or " +
                    "spending, for example money that only passes through your hands.",
            )
            bullet(
                "The switch belongs to each split. Without splits there is one switch, below " +
                    "the note. With splits, each split has its own, and Hide all or Show all " +
                    "sets every split at once.",
            )
            bullet(
                "Hiding changes Statistics only. Hidden amounts still count toward budgets, " +
                    "wallet balances, safe to spend and custom totals, and History still lists " +
                    "them.",
            )
            bullet(
                "In History a transaction with a hidden split carries a crossed-out eye. Tap " +
                    "it to show the transaction in statistics again. Undo hides it back.",
            )
            bullet(
                "In Statistics the N hidden chip counts the hidden splits for the period and " +
                    "wallet. It opens a list where Show in statistics brings one split back.",
            )
            bullet("A transfer has nothing to hide, and transfer fees are always counted.")
        },
        section("Budgets") {
            p(
                "A budget limits the spending of one expense category over a period. Add them " +
                    "in Settings → Budgets. Each category can have only one budget.",
            )
            bullet(
                "The period can be Weekly, Every 2 weeks, Monthly or Custom, a length of 1 to " +
                    "3,650 days.",
            )
            bullet(
                "The bar is neutral below 80% of the limit, amber from 80% and red from 100%.",
            )
            bullet(
                "Budgets are visual only. The app sends no notifications and never stops you " +
                    "from spending.",
            )
            bullet(
                "Every expense in the category counts, including ones hidden from statistics " +
                    "and ones paid from a debt wallet. Transfer fees do not.",
            )
            bullet("Active budgets are shown on the Dashboard.")
        },
        section("Safe to spend") {
            p(
                "Safe to spend is what you can still spend without eating into your budgets: " +
                    "your available balance minus what is left in each active budget.",
            )
            bullet(
                "An overspent budget counts as nothing left, not as a negative amount.",
            )
            bullet(
                "It can be negative: that means your budgets expect more spending than your " +
                    "available money covers.",
            )
            bullet(
                "Savings and debt wallets are not part of available, so they are not part of " +
                    "it either.",
            )
            bullet("The Compact dashboard leaves it out.")
        },
        section("Custom totals") {
            p(
                "A custom total is a named sum of wallet balances, such as Liquid or Bank and " +
                    "Savings. Make them in Settings → Custom totals.",
            )
            bullet(
                "By type adds up every wallet of the types you choose, including wallets you " +
                    "add later. Specific wallets adds up the ones you tick.",
            )
            bullet(
                "A total shows as a card under My totals on the Dashboard when its Dashboard " +
                    "switch is on. Tap the card to see the wallets behind it and their sum.",
            )
            bullet("Drag a total, or use Move up and Move down, to put the cards in order.")
            bullet(
                "A debt wallet that you owe money on counts as a negative amount. An archived " +
                    "wallet stops counting.",
            )
            bullet("Hiding a transaction from statistics does not change a total.")
        },
        section("Presets") {
            p(
                "A preset is a saved starting point for a transaction: its type, wallets, " +
                    "amount, note and splits. Use one for things you record again and again.",
            )
            bullet(
                "Press and hold the + button to pick a preset. Add Transaction opens already " +
                    "filled in, with the date set to now. Load preset… in the Add screen's " +
                    "menu does the same without a long press.",
            )
            bullet(
                "Save as preset: in the Add screen's menu, or in a History row's long-press " +
                    "menu to copy an existing transaction. Give it a name and it is saved " +
                    "without recording anything.",
            )
            bullet(
                "Settings → Presets is the manager: reorder (drag or Move up and Move down), " +
                    "Edit and Delete. Deleting a preset never changes a transaction.",
            )
            bullet(
                "If a wallet or category a preset uses has been archived since, that field is " +
                    "left empty with a note, and you choose another one.",
            )
            bullet(
                "A wallet or category that a preset uses cannot be deleted until the preset is.",
            )
        },
        section("Statistics") {
            p(
                "Statistics summarises income, spending and trends for a period. Hidden splits " +
                    "are left out of everything on this screen except the balances.",
            )
            bullet(
                "Date range: the chips are This week, This month, Last month, Last 3 months, " +
                    "This year and Custom range. More periods lists the rest: Today, " +
                    "Yesterday, Last 7 days, Last 30 days, Last week, This quarter, Last " +
                    "quarter, Last year, Choose month and Choose year. The line under the " +
                    "chips says which days are covered.",
            )
            bullet(
                "Weeks run Monday to Sunday and quarters are Jan–Mar, Apr–Jun, Jul–Sep and " +
                    "Oct–Dec. Last 7 days and Last 30 days are rolling and end today. Relative " +
                    "periods such as This month move on by themselves: open the app next month " +
                    "and it shows the new month. A Custom range, a month or a year you choose " +
                    "stays exactly as picked. The period you choose is remembered when you " +
                    "close the app, and it starts as This month.",
            )
            bullet(
                "Compared with the previous period: a whole month, quarter or year you pick " +
                    "(a chosen month or year, or a Custom range that is exactly one) is " +
                    "compared with the calendar month, quarter or year before it, so December " +
                    "is set against November. Every other period is compared with the same " +
                    "number of days just before it.",
            )
            bullet(
                "Filters sit below the period: Wallet, Category, Tag and Type. Wallet keeps only " +
                    "the splits in the wallet you pick: choosing Bank shows the splits whose " +
                    "wallet is Bank, not every transaction that touched it. Category and Tag " +
                    "let you tick several; a split passes when it has any ticked tag. Type " +
                    "shows only income or only expenses.",
            )
            bullet(
                "Filters combine: a split is counted only when it passes every filter you set, " +
                    "so Bank + Food + lunch means food paid from the bank with the lunch tag. " +
                    "Each filter you set shows as a chip with a cross to take it off, and Clear " +
                    "filters removes them all. The filters are remembered when you close the app.",
            )
            bullet(
                "Search, Amount and From transaction… are filters too. Search uses the same " +
                    "rules as the History search (a note, a split's note, a category, a tag, a " +
                    "wallet or an amount; capital letters do not matter for English letters) " +
                    "and waits a moment after you stop typing. Amount keeps the splits whose " +
                    "own amount is between a minimum and a maximum, both included; fill in " +
                    "only one to leave the other end open.",
            )
            bullet(
                "From transaction… starts the period at a transaction you choose, at its own " +
                    "date and time, and runs it until now, instead of the date range. The " +
                    "transaction itself is included, the end keeps moving, and the period " +
                    "follows the transaction if you change its date. While it is on, the date " +
                    "range is greyed out; take the transaction off to use it again. If the " +
                    "transaction is deleted, this filter goes away by itself.",
            )
            bullet(
                "While any filter is on, a Filtered total card at the top shows the income, " +
                    "expense and net of what passes, how many splits that is, and how many " +
                    "matching splits are hidden from statistics. Below them, in grey, " +
                    "Excluded by filter gives the same figures for what the filters leave out " +
                    "of the same period, so the two together are everything in it. While a " +
                    "category is filtered, By tag lists what each tag on those splits adds " +
                    "up to, biggest first, with an Untagged line for splits that have none " +
                    "(a split with two tags counts for both, so the lines can add up to more " +
                    "than the total). Hidden splits are not in it. The card " +
                    "also shows when the date range is not the default, and Clear filters " +
                    "then puts the range back to This month. Every figure and chart below " +
                    "follows the filters, including the comparison with the previous period and " +
                    "the N hidden count. If nothing passes, you are told so instead of seeing " +
                    "empty charts. Budgets and the wallet balance comparison are never filtered. " +
                    "Transfer fees are counted only when no category, tag or type filter is set, " +
                    "because a fee has none of those.",
            )
            bullet("The N hidden chip lists what is left out and lets you bring it back.")
            sub("Overview")
            bullet("Summary: income, expense and net, with transfer fees shown separately.")
            bullet(
                "Averages and extremes, for income and for expenses: Avg per day (the total " +
                    "divided by the days in the range, counting the first and the last), " +
                    "Largest (the biggest single split) and the number of transactions. A " +
                    "transaction that is split counts once for each split shown, so an income " +
                    "in two splits is two.",
            )
            bullet(
                "Savings rate: income minus expense, as a share of income. It shows a dash " +
                    "when there was no income, and a negative rate in red when you spent more " +
                    "than you earned.",
            )
            bullet(
                "Compared with the previous period: income and expense against the window of " +
                    "the same number of days just before the range, as a percentage up or " +
                    "down. It says No prior data when the earlier window had none of that kind.",
            )
            sub("Cash flow")
            bullet(
                "Net cash flow: income minus expense for each day, or each month for a long " +
                    "range, with the net for the whole range under the title. Green bars are " +
                    "above zero and red bars below it.",
            )
            sub("Income")
            bullet("Income by category: a donut chart in greens and blues of where income came from.")
            bullet(
                "Income trend: income over time, by day for a period of up to 62 days and by " +
                    "month for a longer one.",
            )
            sub("Expense")
            bullet("Expenses by category: a donut chart of where the money went.")
            bullet(
                "Daily spending, or Monthly spending for long periods: how spending moved " +
                    "over time.",
            )
            sub("Budgets")
            bullet(
                "Budget health: how many active budgets are on track (under 80% used), " +
                    "warning (80% up to the limit) and over (at or past the limit). Each " +
                    "budget is counted in its own current period, not in the range you " +
                    "picked, and as on the Budgets screen it counts hidden expenses too. The " +
                    "section only appears when you have an active budget.",
            )
            sub("Wallet comparison")
            bullet(
                "Current wallet balances: a comparison of today's balances. The period does " +
                    "not change it.",
            )
            sub("Net worth")
            bullet(
                "Net worth: a chart of what all your wallets added up to at the end of each " +
                    "day (or month, for long periods) of the chosen period, archived wallets " +
                    "included. Only the period applies: the filters leave it alone, which the " +
                    "line \"All wallets · range only\" says. If the period includes today, the " +
                    "last bar is your net worth now. Days that have not come yet are not shown.",
            )
        },
        section("History") {
            p("History lists your transactions, newest first, with a total for each day.")
            bullet(
                "A day's total is income minus expense. Transfers and fees are left out.",
            )
            bullet(
                "Search finds words in the note, category, tag and wallet name, and amounts.",
            )
            bullet(
                "Filters narrow the list by type, date, wallet, category, tags, amount range " +
                    "and whether a transaction is hidden from statistics. History keeps its own " +
                    "search and filters when you close the app, separate from the ones in " +
                    "Statistics, so narrowing one never narrows the other.",
            )
            bullet(
                "A transaction with splits in several wallets names them, such as Bank + " +
                    "Savings, or Bank +2 for three or more.",
            )
            bullet(
                "The button at the top switches between grouped and expanded. Expanded lists " +
                    "every split of an expense or income as a row of its own, titled by its " +
                    "category and then the note, and the transaction itself is not listed. A " +
                    "transfer stays one row. The choice is remembered.",
            )
            bullet(
                "The calendar button next to it shows a month as a grid, Monday first, in " +
                    "place of the list. Each day shows what happened on it, income minus " +
                    "expense, in green or red; a day with no matching transaction shows no " +
                    "number, and a day that nets to nothing shows ₱0. The search and filters " +
                    "apply, and a split hidden from statistics still counts, since the calendar " +
                    "shows what happened. Use the arrows to change month and Today to come " +
                    "back to this one. If a date range is set, days outside it are greyed out " +
                    "and cannot be tapped. Tap a day to list its transactions under the grid, " +
                    "tap it again to close the list. The button then switches back to the " +
                    "list you were using, and the choice is remembered.",
            )
            bullet(
                "In expanded, search and filters look at one split at a time: filter by a " +
                    "category, wallet, tag, amount or Only hidden, and only the splits that " +
                    "match are listed. Search also looks at the note of the transaction. The " +
                    "day's total counts each split once.",
            )
            bullet(
                "In expanded, a crossed-out eye is on the split that is hidden, and tapping it " +
                    "shows that split alone in statistics again. Tapping a row opens the whole " +
                    "transaction, and swiping a row away deletes the whole transaction, with " +
                    "Undo.",
            )
            bullet("Tap a transaction to edit it.")
            bullet(
                "Swipe a transaction away to delete it. Undo brings it back. A long press " +
                    "also offers Edit, Save as preset and Delete.",
            )
        },
        section("CSV export and import") {
            p(
                "Settings → Data exports your transactions to a CSV file and imports them " +
                    "again. You choose where the file goes with Android's own file picker.",
            )
            bullet(
                "Import shows a preview first: how many transactions, the dates they cover and " +
                    "a few sample rows. Nothing changes until you choose.",
            )
            bullet(
                "Merge adds the transactions that are new and skips the ones already here.",
            )
            bullet(
                "Replace deletes every transaction on this device, with its receipts, then " +
                    "imports the file. Wallets, categories and budgets are kept. It asks you to " +
                    "confirm.",
            )
            bullet(
                "Wallets and categories are matched by name, so the names in the file must be " +
                    "spelled as they are in the app. A name the app does not know is created " +
                    "(a new wallet starts at zero), which would leave you with a duplicate if " +
                    "it was a typo. The preview lists anything that would be created.",
            )
            bullet(
                "Each row is one split. The wallet column holds each split's wallet, or a " +
                    "transfer's source.",
            )
            bullet(
                "CSV holds transactions only: not starting balances, budgets, presets or " +
                    "receipt images. Use a backup for a complete copy.",
            )
        },
        section("Backup and restore") {
            p(
                "A backup is one zip file with all your data and your receipt images: wallets, " +
                    "categories, tags, transactions and their splits, budgets, custom totals " +
                    "and presets.",
            )
            bullet(
                "Settings → Data → Back up saves it where you choose. Keep a copy somewhere " +
                    "that survives uninstalling the app, such as another device or cloud " +
                    "storage of your own.",
            )
            bullet(
                "Restore replaces all data on this device with the backup. The app first says " +
                    "what the backup holds and asks you to confirm, because what is on the " +
                    "device now is deleted and this cannot be undone.",
            )
            bullet("Backups made by older versions of the app can still be restored.")
            bullet(
                "To move to a new phone: back up on the old one, copy the zip across, install " +
                    "the app, then restore.",
            )
        },
        section("Updating the app") {
            p(
                "Every build of PesoBudget is signed with the same key, so installing a newer " +
                    "version over the old one updates it in place and keeps your data.",
            )
            bullet(
                "If Android refuses with App not installed, the new build was signed with a " +
                    "different key. Back up first, uninstall, install the new build and restore.",
            )
            bullet(
                "Uninstalling the app deletes its data. Make a backup before you do.",
            )
        },
        section("Privacy") {
            p("Your money stays on your phone.")
            bullet("The app is 100% offline. It does not have the internet permission.")
            bullet("There are no accounts, analytics, crash reports, ads or cloud storage.")
            bullet(
                "The app sends no notifications. Budget warnings appear on the screen and " +
                    "nowhere else.",
            )
            bullet(
                "Data leaves the device only when you export or back up to a place you " +
                    "choose.",
            )
        },
    )
}
