package com.example.ui.screens

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.ui.theme.SenseiSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupRestoreConfirmationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun controller_cancelDoesNotInvokeRestoreCallback() {
        val restoredUris = mutableListOf<Uri>()
        val controller = RestoreConfirmationController(onConfirmRestore = { restoredUris.add(it) })
        val uri = Uri.parse("content://com.example.provider/document/mi_respaldo.zip")

        controller.requestRestore(uri, "mi_respaldo.zip")
        assertNotNull(controller.pendingRestore)
        assertEquals("mi_respaldo.zip", controller.pendingRestore?.displayName)
        assertEquals(uri, controller.pendingRestore?.uri)
        assertEquals(0, restoredUris.size)

        controller.cancel()
        assertNull(controller.pendingRestore)
        assertEquals(0, restoredUris.size)
    }

    @Test
    fun controller_confirmInvokesRestoreCallbackOnceWithExactUri() {
        val restoredUris = mutableListOf<Uri>()
        val controller = RestoreConfirmationController(onConfirmRestore = { restoredUris.add(it) })
        val uri = Uri.parse("content://com.example.provider/document/respaldo_completo.zip")

        controller.requestRestore(uri, "respaldo_completo.zip")
        controller.confirm()

        assertNull(controller.pendingRestore)
        assertEquals(listOf(uri), restoredUris)

        // Calling confirm again without a pending selection does nothing.
        controller.confirm()
        assertEquals(1, restoredUris.size)
    }

    @Test
    fun dialog_cancelButtonClosesWarningAndDoesNotRestore() {
        var cancelCalls = 0
        var confirmCalls = 0
        val selection = PendingRestoreSelection(
            uri = Uri.parse("content://com.example.provider/document/respaldo_octubre.zip"),
            displayName = "respaldo_octubre.zip"
        )

        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSenseiSemanticColors provides SenseiSemanticColors()) {
                    RestoreBackupConfirmDialog(
                        selection = selection,
                        onCancel = { cancelCalls++ },
                        onConfirm = { confirmCalls++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Archivo: respaldo_octubre.zip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Se combina / agrega:", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Se reemplaza (si el archivo lo incluye):", substring = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("cancel_restore_backup_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, cancelCalls)
        assertEquals(0, confirmCalls)
    }

    @Test
    fun dialog_confirmButtonTriggersRestoreOnce() {
        var cancelCalls = 0
        var confirmCalls = 0
        val selection = PendingRestoreSelection(
            uri = Uri.parse("content://com.example.provider/document/respaldo_octubre.zip"),
            displayName = "respaldo_octubre.zip"
        )

        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSenseiSemanticColors provides SenseiSemanticColors()) {
                    RestoreBackupConfirmDialog(
                        selection = selection,
                        onCancel = { cancelCalls++ },
                        onConfirm = { confirmCalls++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("confirm_restore_backup_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(0, cancelCalls)
        assertEquals(1, confirmCalls)
    }
}
