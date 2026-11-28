package com.pesobudget.app.domain.model

enum class WalletType { CASH, BANK, E_WALLET, CREDIT, SAVINGS, OTHER }

enum class CategoryType { EXPENSE, INCOME }

enum class TransactionType { EXPENSE, INCOME, TRANSFER }

/** Which wallet a transfer fee is taken from. */
enum class FeePayer { SOURCE, DESTINATION }

enum class PeriodType { WEEKLY, BIWEEKLY, MONTHLY, CUSTOM }
