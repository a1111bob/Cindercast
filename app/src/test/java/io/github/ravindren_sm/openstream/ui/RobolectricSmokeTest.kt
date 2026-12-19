package io.github.ravindren_sm.openstream.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.ui.theme.OpenStreamTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class RobolectricSmokeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `OpenStreamTheme renders on 1920x1080 Fire TV canvas`() {
        rule.setContent {
            OpenStreamTheme {
                Text("Cindercast")
            }
        }
        rule.onNodeWithText("Cindercast").assertIsDisplayed()
    }
}
