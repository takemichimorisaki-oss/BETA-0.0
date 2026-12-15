package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.theme.SenseiPinguiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingSenseiBottomBarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun floatingBottomBar_rendersFiveTabsAndSwitchesSelection() {
        var currentSelectedRoute = "dojo"
        val items = listOf(
            FloatingNavItem("dojo", "dojo", "Dojo", Icons.Filled.Home, Icons.Outlined.Home),
            FloatingNavItem("library", "library", "Biblioteca", Icons.AutoMirrored.Filled.LibraryBooks, Icons.AutoMirrored.Outlined.LibraryBooks),
            FloatingNavItem("plan", "plan", "Plan", Icons.AutoMirrored.Filled.EventNote, Icons.AutoMirrored.Outlined.EventNote),
            FloatingNavItem("study", "study", "Estudiar", Icons.Filled.School, Icons.Outlined.School),
            FloatingNavItem("backup", "backup", "Respaldo", Icons.Filled.Backup, Icons.Outlined.Backup)
        )

        composeTestRule.setContent {
            SenseiPinguiTheme {
                var selected by remember { mutableStateOf("dojo") }
                FloatingSenseiBottomBar(
                    items = items,
                    selectedTab = selected,
                    onSelectTab = {
                        selected = it
                        currentSelectedRoute = it
                    }
                )
            }
        }

        listOf("Dojo", "Biblioteca", "Plan", "Estudiar", "Respaldo").forEach { label ->
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }

        composeTestRule.onNodeWithTag("nav_dojo").assertIsSelected()
        composeTestRule.onNodeWithTag("nav_library").assertIsNotSelected()

        composeTestRule.onNodeWithTag("nav_library").performClick()
        composeTestRule.waitForIdle()

        assertEquals("library", currentSelectedRoute)
        composeTestRule.onNodeWithTag("nav_library").assertIsSelected()
        composeTestRule.onNodeWithTag("nav_dojo").assertIsNotSelected()
    }
}
