package com.example.expenses

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test

class EntryScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun requiresAmountAndMerchant() {
        compose.setContent { MaterialTheme { EntryScreen(onBack = {}) { _, _, _, _, _ -> } } }
        compose.onNodeWithText("Save transaction").assertIsNotEnabled()
        compose.onNodeWithText("Amount in INR").performTextInput("12.50")
        compose.onNodeWithText("Merchant or description").performTextInput("Example cafe")
        compose.onNodeWithText("Save transaction").assertIsEnabled()
    }
}
