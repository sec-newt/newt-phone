package io.github.secnewt.dialer.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import io.github.secnewt.dialer.contacts.Contact
import io.github.secnewt.dialer.contacts.Dnd
import io.github.secnewt.dialer.contacts.DndCalls
import io.github.secnewt.dialer.contacts.PhoneEntry
import io.github.secnewt.ui.NewtLook
import io.github.secnewt.ui.NewtLookTheme
import io.github.secnewt.ui.NewtTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Screenshots, accessibility checks and taps for Favorites, Contacts and a contact's page. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
@OptIn(ExperimentalRoborazziApi::class)
class ContactsScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val contacts = listOf(
        Contact(
            1,
            "Mom",
            starred = true,
            phones = listOf(PhoneEntry("5550197731", "Mobile")),
            photoUri = "test://mom",
            thumbnailUri = "test://mom",
        ),
        Contact(
            2,
            "Alex Rivera",
            starred = true,
            phones = listOf(PhoneEntry("5550142290", "Mobile"), PhoneEntry("5550148800", "Work")),
        ),
        Contact(
            3,
            "Dr. Patel's office",
            starred = true,
            phones = listOf(PhoneEntry("5550161234", "Work")),
            photoUri = "test://patel",
            thumbnailUri = "test://patel",
        ),
        Contact(5, "Jordan", starred = true, phones = listOf(PhoneEntry("5550170000", "Mobile"))),
        Contact(6, "DART Paratransit reservations", starred = true, phones = listOf(PhoneEntry("2145550100", "Work"))),
        Contact(4, "Pharmacy", starred = false, phones = listOf(PhoneEntry("8005550000", "Main"))),
    )

    /** Stands in for real photos: a flat color per contact, so screenshots show photo tiles. */
    private val fakePhotos = PhotoLoader { uri, size ->
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(if (uri.endsWith("mom")) 0xFF8A6A55.toInt() else 0xFF4A5A7A.toInt())
        bitmap.asImageBitmap()
    }

    private fun render(name: String, dark: Boolean, fontScale: Float = 1f, terminal: Boolean = false, content: @Composable () -> Unit) =
        composeRule.renderScreen(name, dark, fontScale, terminal) {
            CompositionLocalProvider(LocalPhotoLoader provides fakePhotos, content = content)
        }

    @Composable
    private fun WithTabs(tab: Tab, content: @Composable () -> Unit) {
        Scaffold(bottomBar = { DialerTabBar(selected = tab, onSelect = {}) }) { padding ->
            Box(Modifier.padding(padding)) { content() }
        }
    }

    @Composable
    private fun Favorites(
        dnd: DndCalls,
        list: List<Contact> = contacts,
        hasAccess: Boolean = true,
        dndExplained: Boolean = false,
        onDndExplained: () -> Unit = {},
        onOpenDndSettings: () -> Unit = {},
        onOpenContact: (Contact) -> Unit = {},
        onCall: (String) -> Unit = {},
        onContactAction: (NumberAction, Contact, String?) -> Unit = { _, _, _ -> },
    ) =
        FavoritesScreen(
            contacts = list,
            hasAccess = hasAccess,
            dnd = dnd,
            onOpenSettings = {},
            onAllowAccess = {},
            onOpenContact = onOpenContact,
            onCall = onCall,
            onOpenDndSettings = onOpenDndSettings,
            onContactAction = onContactAction,
            dndExplained = dndExplained,
            onDndExplained = onDndExplained,
        )

    @Composable
    private fun Contacts(
        query: String = "",
        onToggleStar: (Contact) -> Unit = {},
        onContactAction: (NumberAction, Contact, String?) -> Unit = { _, _, _ -> },
    ) =
        ContactsScreen(
            contacts = contacts,
            hasAccess = true,
            query = query,
            onQueryChange = {},
            onOpenSettings = {},
            onAllowAccess = {},
            onOpenContact = {},
            onToggleStar = onToggleStar,
            onContactAction = onContactAction,
        )

    @Test
    fun favoritesTerminalDark() = render("terminal_favorites_dark", dark = true, terminal = true) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.STARRED) }
    }

    @Test
    fun favoritesTerminalLargestFont() = render("terminal_favorites_light_font200", dark = false, fontScale = 2f, terminal = true) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.CONTACTS) }
    }

    @Test
    fun favoritesStarredDndLight() = render("favorites_dnd-starred_light", dark = false) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.STARRED) }
    }

    @Test
    fun favoritesNoCallsDndDark() = render("favorites_dnd-none_dark", dark = true) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.NONE) }
    }

    @Test
    fun favoritesLargestFont() = render("favorites_dnd-contacts_light_font200", dark = false, fontScale = 2f) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.CONTACTS) }
    }

    @Test
    fun favoritesDndChipDark() = render("favorites_dnd-none-chip_dark", dark = true) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.NONE, dndExplained = true) }
    }

    @Test
    fun favoritesDndChipLargestFont() = render("favorites_dnd-none-chip_dark_font200", dark = true, fontScale = 2f) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.NONE, dndExplained = true) }
    }

    @Test
    fun favoritesHoldMenuDark() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                CompositionLocalProvider(LocalPhotoLoader provides fakePhotos) {
                    WithTabs(Tab.FAVORITES) { Favorites(DndCalls.STARRED) }
                }
            }
        }
        composeRule.onNodeWithText("Alex Rivera").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from favorites").assertIsDisplayed()
        captureScreenRoboImage("build/screenshots/favorites_hold-menu_dark.png")
    }

    @Test
    fun favoritesEmptyDark() = render("favorites_empty_dark", dark = true) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.STARRED, list = contacts.map { it.copy(starred = false) }) }
    }

    @Test
    fun favoritesNoAccessLight() = render("favorites_no-access_light", dark = false) {
        WithTabs(Tab.FAVORITES) { Favorites(DndCalls.UNKNOWN, list = emptyList(), hasAccess = false) }
    }

    @Test
    fun contactsLight() = render("contacts_light", dark = false) { WithTabs(Tab.CONTACTS) { Contacts() } }

    @Test
    fun contactsDarkLargestFont() = render("contacts_dark_font200", dark = true, fontScale = 2f) {
        WithTabs(Tab.CONTACTS) { Contacts() }
    }

    @Test
    fun contactsSearchLight() = render("contacts_search_light", dark = false) {
        WithTabs(Tab.CONTACTS) { Contacts(query = "pat") }
    }

    @Test
    fun contactStarredDark() = render("contact_starred_dark", dark = true) {
        ContactDetailScreen(contacts[1], DndCalls.STARRED, onBack = {}, onToggleStar = {}, onCall = {})
    }

    /** The terminal look adds a prompt line above the title; ✏ must sit beside the title, not on it. */
    @Test
    fun contactTerminalDark() = render("terminal_contact_dark", dark = true, terminal = true) {
        ContactDetailScreen(contacts[1], DndCalls.STARRED, onBack = {}, onToggleStar = {}, onCall = {})
    }

    @Test
    fun contactWithPhotoDark() = render("contact_photo_dark", dark = true) {
        ContactDetailScreen(contacts[0], DndCalls.STARRED, onBack = {}, onToggleStar = {}, onCall = {})
    }

    @Test
    fun contactNotStarredLargestFont() = render("contact_not-starred_light_font200", dark = false, fontScale = 2f) {
        ContactDetailScreen(contacts[5], DndCalls.STARRED, onBack = {}, onToggleStar = {}, onCall = {})
    }

    @Test
    fun favoritesShowOnlyStarredContacts() {
        composeRule.setContent { NewtTheme(darkTheme = false) { Favorites(DndCalls.STARRED) } }
        // Alphabetical, so the first tiles are on screen without scrolling.
        composeRule.onNodeWithText("Alex Rivera").assertIsDisplayed()
        composeRule.onNodeWithText("DART Paratransit reservations").assertIsDisplayed()
        composeRule.onNodeWithText("Pharmacy").assertDoesNotExist()
    }

    @Test
    fun tilesHaveNoCornerButton() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Favorites(DndCalls.STARRED) } }
        composeRule.onNodeWithContentDescription("Open Alex Rivera's contact").assertDoesNotExist()
    }

    @Test
    fun holdingAFavoriteOffersOpenTextEditAndRemove() {
        val opened = mutableListOf<Long>()
        val actions = mutableListOf<Triple<NumberAction, Long, String?>>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Favorites(
                    DndCalls.STARRED,
                    onOpenContact = { opened += it.id },
                    onCall = { error("should not call") },
                    onContactAction = { a, c, n -> actions += Triple(a, c.id, n) },
                )
            }
        }
        composeRule.onNodeWithText("Alex Rivera").performTouchInput { longClick() }
        composeRule.onNodeWithText("Send a text").assertIsDisplayed()
        composeRule.onNodeWithText("Edit contact").assertIsDisplayed()
        composeRule.onNodeWithText("Remove from favorites").performClick()
        assertEquals(listOf(Triple(NumberAction.REMOVE_FAVORITE, 2L, "5550142290")), actions)

        composeRule.onNodeWithText("Alex Rivera").performTouchInput { longClick() }
        composeRule.onNodeWithText("Open contact").performClick()
        assertEquals(listOf(2L), opened)
    }

    @Test
    fun talkBackOffersTheHoldMenuAsActions() {
        val actions = mutableListOf<NumberAction>()
        var opened = 0
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Favorites(
                    DndCalls.STARRED,
                    onOpenContact = { opened++ },
                    onContactAction = { a, _, _ -> actions += a },
                )
            }
        }
        val tile = composeRule.onNode(hasText("Alex Rivera") and hasClickAction(), useUnmergedTree = false)
        val labels = tile.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
        assertEquals(listOf("Open contact", "Send a text", "Edit contact", "Remove from favorites"), labels)
        composeRule.runOnUiThread {
            tile.fetchSemanticsNode().config[SemanticsActions.CustomActions]
                .forEach { it.action() }
        }
        assertEquals(1, opened)
        assertEquals(listOf(NumberAction.MESSAGE, NumberAction.EDIT_CONTACT, NumberAction.REMOVE_FAVORITE), actions)
    }

    @Test
    fun noDndNoteWhenFavoritesCanRing() {
        listOf(DndCalls.STARRED, DndCalls.CONTACTS, DndCalls.ANYONE, DndCalls.UNKNOWN).forEach { dnd ->
            assertFalse(Dnd.blocksFavorites(dnd))
        }
        composeRule.setContent { NewtTheme(darkTheme = true) { Favorites(DndCalls.CONTACTS) } }
        composeRule.onNodeWithText("Do Not Disturb").assertDoesNotExist()
        composeRule.onNodeWithText("Do Not Disturb blocks favorites").assertDoesNotExist()
    }

    @Test
    fun theDndExplanationShowsOnceThenBecomesAChip() {
        var explained by mutableStateOf(false)
        var settingsOpened = 0
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Favorites(
                    DndCalls.NONE,
                    dndExplained = explained,
                    onDndExplained = { explained = true },
                    onOpenDndSettings = { settingsOpened++ },
                )
            }
        }
        composeRule.onNodeWithText("Open Do Not Disturb settings").assertIsDisplayed()
        composeRule.onNodeWithText("Got it").performClick()
        assertTrue(explained)
        composeRule.onNodeWithText("Open Do Not Disturb settings").assertDoesNotExist()
        composeRule.onNodeWithText("Do Not Disturb blocks favorites").performClick()
        composeRule.onNodeWithText("Open settings").performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun openingDndSettingsFromTheCardAlsoCountsAsRead() {
        var explained = false
        var settingsOpened = 0
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Favorites(DndCalls.NONE, onDndExplained = { explained = true }, onOpenDndSettings = { settingsOpened++ })
            }
        }
        composeRule.onNodeWithText("Open Do Not Disturb settings").performClick()
        assertTrue(explained)
        assertEquals(1, settingsOpened)
    }

    @Test
    fun tappingTheStarTogglesThatContact() {
        val toggled = mutableListOf<Long>()
        composeRule.setContent { NewtTheme(darkTheme = false) { Contacts(onToggleStar = { toggled += it.id }) } }
        composeRule.onNodeWithContentDescription("Add Pharmacy to favorites").performClick()
        composeRule.onNodeWithContentDescription("Remove Mom from favorites").performClick()
        assertEquals(listOf(4L, 1L), toggled)
    }

    @Test
    fun callingFromFavoritesUsesTheirNumber() {
        val called = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = false) {
                FavoritesScreen(
                    contacts = contacts,
                    hasAccess = true,
                    dnd = DndCalls.STARRED,
                    onOpenSettings = {},
                    onAllowAccess = {},
                    onOpenContact = {},
                    onCall = { called += it },
                    onOpenDndSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("Alex Rivera").performClick()
        assertEquals(listOf("5550142290"), called)
    }

    @Test
    fun holdingAContactOffersEditCopyAndText() {
        val actions = mutableListOf<Triple<NumberAction, Long, String?>>()
        composeRule.setContent {
            NewtTheme(darkTheme = false) { Contacts(onContactAction = { a, c, n -> actions += Triple(a, c.id, n) }) }
        }
        composeRule.onNodeWithText("Pharmacy").performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy number").assertIsDisplayed()
        composeRule.onNodeWithText("Send a text").assertIsDisplayed()
        composeRule.onNodeWithText("Edit contact").performClick()
        assertEquals(listOf(Triple(NumberAction.EDIT_CONTACT, 4L, "8005550000")), actions)
    }

    @Test
    fun aContactsPageEditsInContactsAndHasANumberMenu() {
        val actions = mutableListOf<Pair<NumberAction, String?>>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                ContactDetailScreen(
                    contacts[1],
                    DndCalls.STARRED,
                    onBack = {},
                    onToggleStar = {},
                    onCall = {},
                    onContactAction = { a, _, n -> actions += a to n },
                    isBlocked = { it == "5550148800" },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Edit contact").performClick()
        composeRule.onNodeWithText(formatCaller("5550148800")).performClick()
        composeRule.onNodeWithText("Block number").assertDoesNotExist()
        composeRule.onNodeWithText("Copy number").performClick()
        assertEquals(listOf(NumberAction.EDIT_CONTACT to null, NumberAction.COPY to "5550148800"), actions)
    }

    @Test
    fun eachNumberHasCallAndTextButtons() {
        val called = mutableListOf<String>()
        val actions = mutableListOf<Pair<NumberAction, String?>>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                ContactDetailScreen(
                    contacts[1],
                    DndCalls.STARRED,
                    onBack = {},
                    onToggleStar = {},
                    onCall = { called += it },
                    onContactAction = { a, _, n -> actions += a to n },
                )
            }
        }
        val phone = contacts[1].phones.first()
        val formatted = formatCaller(phone.number)
        composeRule.onNodeWithContentDescription("Call ${phone.label}, $formatted").assertHeightIsAtLeast(56.dp).performClick()
        composeRule.onNodeWithContentDescription("Text ${phone.label}, $formatted").assertHeightIsAtLeast(56.dp).performClick()
        assertEquals(listOf(phone.number), called)
        assertEquals(listOf(NumberAction.MESSAGE to phone.number), actions)
    }

    @Test
    fun contactFavoriteIsAnOnOffSwitch() {
        var toggled = 0
        composeRule.showScreen {
            CompositionLocalProvider(LocalPhotoLoader provides fakePhotos) {
                ContactDetailScreen(contacts[1], DndCalls.STARRED, onBack = {}, onToggleStar = { toggled++ }, onCall = {})
            }
        }
        composeRule.onNodeWithText("Favorite").assertIsOn().performClick()
        assertEquals(1, toggled)
    }

    @Test
    fun contactNumbersSitInACard() {
        composeRule.showScreen {
            CompositionLocalProvider(LocalPhotoLoader provides fakePhotos) {
                ContactDetailScreen(contacts[1], DndCalls.STARRED, onBack = {}, onToggleStar = {}, onCall = {})
            }
        }
        composeRule.onNodeWithText("Numbers").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }
}
