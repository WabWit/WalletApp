package com.pesobudget.app.domain.model

data class SuggestedCategory(val name: String, val type: CategoryType, val icon: String, val color: Long)

/**
 * Common names offered during onboarding. Nothing here is ever created unless the user
 * selects it and confirms.
 */
object SuggestedCategories {
    val all: List<SuggestedCategory> = listOf(
        expense("Food & Dining", "restaurant", 0xFFE57373),
        expense("Groceries", "groceries", 0xFF81C784),
        expense("Transportation", "transport", 0xFF64B5F6),
        expense("Utilities", "utilities", 0xFFFFD54F),
        expense("Rent", "home", 0xFFBA68C8),
        expense("Health", "health", 0xFF4DB6AC),
        expense("Shopping", "shopping", 0xFFF06292),
        expense("Entertainment", "entertainment", 0xFF9575CD),
        expense("Education", "education", 0xFF4FC3F7),
        income("Salary", "work", 0xFF66BB6A),
        income("Allowance", "gift", 0xFF26C6DA),
        income("Business", "store", 0xFFFFB74D),
        income("Gifts", "gift", 0xFFF48FB1),
        income("Other income", "other", 0xFF90A4AE),
    )

    private fun expense(name: String, icon: String, color: Long) =
        SuggestedCategory(name, CategoryType.EXPENSE, icon, color)

    private fun income(name: String, icon: String, color: Long) =
        SuggestedCategory(name, CategoryType.INCOME, icon, color)
}
