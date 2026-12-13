package ru.course.cityservices.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.course.cityservices.MainActivity

@RunWith(AndroidJUnit4::class)
class CityServicesFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(tag: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun login_validation_creation_history_and_recreation() {
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("login").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag("logout").fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodesWithTag("logout").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("logout").performClick(); waitFor("login")
        }
        compose.onNodeWithTag("demo").performClick()
        compose.onNodeWithTag("login").performClick()
        waitFor("service-1")
        compose.onNodeWithTag("service-1").performClick()
        waitFor("comment")
        val comment = "Проверка UI ${UUID.randomUUID()}"
        compose.onNodeWithTag("comment").performTextInput(comment)
        compose.onNodeWithTag("create-request").performScrollTo().assertIsDisplayed().performClick()
        waitFor("error")
        compose.onNodeWithTag("address").performScrollTo().performTextInput("ул. Учебная, 14")
        compose.onNodeWithTag("create-request").performScrollTo().assertIsDisplayed().performClick()
        waitFor("refresh-requests")
        compose.onNodeWithText(comment).assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        waitFor("refresh-requests")
        compose.onNodeWithText(comment).assertIsDisplayed()
    }
}
