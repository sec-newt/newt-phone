package io.github.secnewt.dialer

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import io.github.secnewt.dialer.announce.AnnounceMode
import io.github.secnewt.dialer.announce.AnnounceSettings
import io.github.secnewt.dialer.announce.Announcement
import io.github.secnewt.dialer.announce.CallAnnouncer
import io.github.secnewt.dialer.calls.CallGroup
import io.github.secnewt.dialer.calls.CallHistory
import io.github.secnewt.dialer.calls.CallHistoryRequest
import io.github.secnewt.dialer.calls.CallLogRepository
import io.github.secnewt.dialer.calls.CallPhase
import io.github.secnewt.dialer.calls.CallStart
import io.github.secnewt.dialer.calls.Caller
import io.github.secnewt.dialer.calls.ContactSearchRequest
import io.github.secnewt.dialer.calls.Dialpad
import io.github.secnewt.dialer.calls.LiveCalls
import io.github.secnewt.dialer.calls.RingSettings
import io.github.secnewt.dialer.contacts.Contact
import io.github.secnewt.dialer.contacts.ContactList
import io.github.secnewt.dialer.contacts.ContactsRepository
import io.github.secnewt.dialer.contacts.DndCalls
import io.github.secnewt.dialer.incall.CallManager
import io.github.secnewt.dialer.incall.InCallActivity
import io.github.secnewt.dialer.screening.BlockList
import io.github.secnewt.dialer.screening.BlockRule
import io.github.secnewt.dialer.screening.BlockSync
import io.github.secnewt.dialer.screening.PhoneNumbers
import io.github.secnewt.dialer.screening.ScreenedCall
import io.github.secnewt.dialer.screening.ScreeningLog
import io.github.secnewt.dialer.screening.SpamSettings
import io.github.secnewt.dialer.screening.SpamSettingsStore
import io.github.secnewt.dialer.screening.SystemBlockList
import io.github.secnewt.dialer.ui.BlockListScreen
import io.github.secnewt.dialer.ui.ContactDetailScreen
import io.github.secnewt.dialer.ui.ContactsPhotoLoader
import io.github.secnewt.dialer.ui.ContactsScreen
import io.github.secnewt.dialer.ui.DialerTabBar
import io.github.secnewt.dialer.ui.DialpadIcon
import io.github.secnewt.dialer.ui.DialpadScreen
import io.github.secnewt.dialer.ui.FavoritesScreen
import io.github.secnewt.dialer.ui.LocalPhotoLoader
import io.github.secnewt.dialer.ui.NumberAction
import io.github.secnewt.dialer.ui.RecentsScreen
import io.github.secnewt.dialer.ui.ReturnToCallBar
import io.github.secnewt.dialer.ui.SpamProtectionScreen
import io.github.secnewt.dialer.ui.SpamSettingsScreen
import io.github.secnewt.dialer.ui.SystemSetting
import io.github.secnewt.dialer.ui.Tab
import io.github.secnewt.dialer.ui.UnknownCallersScreen
import io.github.secnewt.dialer.ui.clipboardText
import io.github.secnewt.dialer.ui.copyNumber
import io.github.secnewt.dialer.voicemail.VoicemailNotifier
import io.github.secnewt.dialer.voicemail.VoicemailReceiver
import io.github.secnewt.ui.NewtLookTheme
import io.github.secnewt.ui.NewtTheme
import io.github.secnewt.ui.newtContainerColor
import io.github.secnewt.ui.rememberFamilyLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** TABS shows Calls, Favorites or Contacts with the bottom bar; the others are full pages. */
private enum class Screen { TABS, SETTINGS, UNKNOWN_CALLERS, BLOCK_LIST, CONTACT, SPAM, DIALPAD }

private const val KEY_TONE_VOLUME = 80
private const val KEY_TONE_MILLIS = 120

/** Stands in for a number when the call is to voicemail. */
private const val VOICEMAIL = "voicemail"

private const val STATE_PENDING_CALL = "pending_call"
private const val STATE_VOICEMAIL_ACCOUNT = "voicemail_account"

private val ANNOUNCE_PERMISSIONS = arrayOf(
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.READ_CONTACTS,
)

class MainActivity : ComponentActivity() {

    private val store by lazy { SpamSettingsStore(this) }
    private val contactsRepo by lazy { ContactsRepository(this) }
    private val photoLoader by lazy { ContactsPhotoLoader(this) }
    private val callLogRepo by lazy { CallLogRepository(this) }
    private val caller by lazy { Caller(this) }
    private val systemBlockList by lazy { SystemBlockList(this) }

    /** True once exact numbers are known to be on Android's block list as well. */
    private var systemBlockListSynced by mutableStateOf(false)

    private var callLogAccess by mutableStateOf(false)
    private var callGroups by mutableStateOf(emptyList<CallGroup>())
    private var callMessage by mutableStateOf<String?>(null)

    /** The number waiting for the person to answer the "make phone calls" question. */
    private var pendingCall: String? = null

    /** The SIM to call voicemail on, from a tapped voicemail notification; used once. */
    private var voicemailAccount: PhoneAccountHandle? = null

    private val requestCallPhone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Allowed: calls directly. Not allowed: opens the phone app with the number filled in.
        pendingCall?.let(::placeCall)
        pendingCall = null
    }

    private val requestCallLog = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        callMessage = if (granted) {
            null
        } else {
            "Call history access wasn't allowed. If no question appeared, turn on " +
                "Call logs in Settings, Apps, ${getString(R.string.app_name)}, Permissions."
        }
        refreshCallLog()
    }

    private var screeningRoleHeld by mutableStateOf(false)
    private var phoneAppRoleHeld by mutableStateOf(false)
    private var keypadTones by mutableStateOf(true)
    private var ringSettings by mutableStateOf(RingSettings())

    /** Made on the first key press and kept, so tones start without delay. */
    private var toneGenerator: ToneGenerator? = null

    /** Asked to become the phone app and didn't (often Android's restricted settings). */
    private var phoneAppDenied by mutableStateOf(false)

    /** A number another app asked to dial (a tel: link), waiting to be shown on the dialpad. */
    private var incomingDial by mutableStateOf<String?>(null)
    private var openRecents by mutableStateOf(false)
    private var incomingSearch by mutableStateOf<String?>(null)
    private var resumed by mutableStateOf(false)

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Without it the call screen still opens; only the notification is missing.
    }
    private var recentCalls by mutableStateOf(emptyList<ScreenedCall>())
    private var settings by mutableStateOf(SpamSettings())
    private var blockRules by mutableStateOf(emptyList<BlockRule>())
    private var announce by mutableStateOf(AnnounceSettings())
    private var announceMessage by mutableStateOf<String?>(null)

    private var contactsAccess by mutableStateOf(false)
    private var contacts by mutableStateOf(emptyList<Contact>())
    private var dndCalls by mutableStateOf(DndCalls.UNKNOWN)
    private var contactsMessage by mutableStateOf<String?>(null)

    /** Which help paragraphs were read once and are now one-line chips. */
    private val tipsPrefs by lazy { getSharedPreferences("tips", MODE_PRIVATE) }
    private var dndExplained by mutableStateOf(false)
    private var spamStatusExplained by mutableStateOf(false)

    /** The mode waiting for the person to grant permissions. */
    private var pendingAnnounceMode: AnnounceMode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A call waiting on the "make phone calls" question survives the screen being recreated.
        savedInstanceState?.let {
            pendingCall = it.getString(STATE_PENDING_CALL)
            voicemailAccount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                it.getParcelable(STATE_VOICEMAIL_ACCOUNT, PhoneAccountHandle::class.java)
            } else {
                @Suppress("DEPRECATION")
                it.getParcelable(STATE_VOICEMAIL_ACCOUNT)
            }
        }
        dndExplained = tipsPrefs.getBoolean(DND_EXPLAINED, false)
        spamStatusExplained = tipsPrefs.getBoolean(SPAM_STATUS_EXPLAINED, false)
        enableEdgeToEdge()
        // A recreated screen (rotation) must not call voicemail again.
        handleRequest(intent, recreated = savedInstanceState != null)
        val roleManager = getSystemService(RoleManager::class.java)
        setContent {
            NewtTheme {
                // Follows Newt Home's look (`look terminal` / `look clean`); clean without it.
                NewtLookTheme(rememberFamilyLook(), host = "phone") {
                    CompositionLocalProvider(LocalPhotoLoader provides photoLoader) {
                        var screen by rememberSaveable { mutableStateOf(Screen.TABS) }
                        var tab by rememberSaveable { mutableStateOf(Tab.FAVORITES) }
                        // Swipe sideways between the tabs. The tab bar follows where a swipe or tap is
                        // heading; [tab] changes once the page has settled.
                        val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
                        LaunchedEffect(pager.settledPage) { tab = Tab.entries[pager.settledPage] }
                        LaunchedEffect(tab) {
                            if (pager.settledPage != tab.ordinal) pager.animateScrollToPage(tab.ordinal)
                        }
                        var openContactId by rememberSaveable { mutableStateOf<Long?>(null) }
                        var contactQuery by rememberSaveable { mutableStateOf("") }
                        var dialNumber by rememberSaveable { mutableStateOf("") }
                        val requestRole = rememberLauncherForActivityResult(
                            ActivityResultContracts.StartActivityForResult(),
                        ) { refresh() }
                        val requestPhoneAppRole = rememberLauncherForActivityResult(
                            ActivityResultContracts.StartActivityForResult(),
                        ) {
                            refresh()
                            phoneAppDenied = !phoneAppRoleHeld
                            if (phoneAppRoleHeld) askForNotifications()
                        }
                        val liveCalls by CallManager.calls.collectAsState()
                        val ongoingCall = LiveCalls.primary(liveCalls)?.takeIf { it.phase != CallPhase.ENDED }

                        LaunchedEffect(openRecents) {
                            if (openRecents) {
                                screen = Screen.TABS
                                tab = Tab.RECENTS
                                openRecents = false
                            }
                        }
                        // Looking at Recents clears Android's missed-call notification.
                        LaunchedEffect(screen == Screen.TABS && tab == Tab.RECENTS && resumed) {
                            if (screen == Screen.TABS && tab == Tab.RECENTS && resumed) clearMissedCalls()
                        }
                        // "call mom" from Newt Home: Contacts, searched for the name. Never calls.
                        LaunchedEffect(incomingSearch) {
                            incomingSearch?.let {
                                contactQuery = it
                                screen = Screen.TABS
                                tab = Tab.CONTACTS
                                incomingSearch = null
                            }
                        }
                        LaunchedEffect(incomingDial) {
                            incomingDial?.let {
                                dialNumber = it
                                screen = Screen.DIALPAD
                                incomingDial = null
                            }
                        }
                        val requestAnnouncePermissions = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestMultiplePermissions(),
                        ) { results ->
                            val mode = pendingAnnounceMode
                            pendingAnnounceMode = null
                            if (mode != null && results.values.all { it }) {
                                updateAnnounce(announce.copy(mode = mode))
                                announceMessage = null
                            } else {
                                announceMessage = "Announcing needs Phone, Call log and Contacts access. " +
                                    "Nothing was changed."
                            }
                        }
                        val requestContactsPermissions = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestMultiplePermissions(),
                        ) { results ->
                            if (results.values.all { it }) {
                                contactsMessage = null
                                refreshContacts()
                                refreshCallLog()
                            } else {
                                contactsMessage = "Contacts access wasn't allowed. If no question appeared, turn on " +
                                    "Contacts in Settings, Apps, ${getString(R.string.app_name)}, Permissions."
                            }
                        }

                        BackHandler(enabled = screen != Screen.TABS || tab != Tab.FAVORITES) {
                            when (screen) {
                                Screen.TABS -> tab = Tab.FAVORITES
                                Screen.BLOCK_LIST, Screen.UNKNOWN_CALLERS, Screen.SPAM -> screen = Screen.SETTINGS
                                else -> screen = Screen.TABS
                            }
                        }

                        val openSettings = { screen = Screen.SETTINGS }
                        val openContact = { contact: Contact ->
                            openContactId = contact.id
                            screen = Screen.CONTACT
                        }
                        val allowContacts = { requestContactsPermissions.launch(ContactsRepository.PERMISSIONS) }
                        val enableScreening = {
                            requestRole.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                        }

                        when (screen) {
                            Screen.TABS -> Scaffold(
                                containerColor = newtContainerColor(),
                                topBar = {
                                    ongoingCall?.let { ReturnToCallBar(it, onClick = ::openCallScreen) }
                                },
                                bottomBar = {
                                    DialerTabBar(selected = Tab.entries[pager.targetPage], onSelect = { tab = it })
                                },
                                floatingActionButton = {
                                    LargeFloatingActionButton(
                                        onClick = { screen = Screen.DIALPAD },
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ) {
                                        Icon(DialpadIcon, contentDescription = "Open dialpad", modifier = Modifier.size(36.dp))
                                    }
                                },
                                contentWindowInsets = WindowInsets(0),
                            ) { padding ->
                                HorizontalPager(
                                    state = pager,
                                    key = { Tab.entries[it] },
                                    modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                                ) { page ->
                                    when (Tab.entries[page]) {
                                        Tab.RECENTS -> RecentsScreen(
                                            groups = callGroups,
                                            hasAccess = callLogAccess,
                                            screened = recentCalls,
                                            roleHeld = screeningRoleHeld,
                                            onOpenSettings = openSettings,
                                            onEnableSpamProtection = enableScreening,
                                            onAllowAccess = { requestCallLog.launch(Manifest.permission.READ_CALL_LOG) },
                                            onCall = ::call,
                                            message = callMessage,
                                            onNumberAction = ::onNumberAction,
                                            isBlocked = { BlockList.match(blockRules, it) != null },
                                        )
                                        Tab.FAVORITES -> FavoritesScreen(
                                            contacts = contacts,
                                            hasAccess = contactsAccess,
                                            dnd = dndCalls,
                                            onOpenSettings = openSettings,
                                            onAllowAccess = allowContacts,
                                            onOpenContact = openContact,
                                            onCall = ::call,
                                            onOpenDndSettings = ::openDndSettings,
                                            dndExplained = dndExplained,
                                            onDndExplained = ::markDndExplained,
                                            message = contactsMessage,
                                            onContactAction = ::onContactAction,
                                        )
                                        Tab.CONTACTS -> ContactsScreen(
                                            contacts = contacts,
                                            hasAccess = contactsAccess,
                                            query = contactQuery,
                                            onQueryChange = { contactQuery = it },
                                            onOpenSettings = openSettings,
                                            onAllowAccess = allowContacts,
                                            onOpenContact = openContact,
                                            onToggleStar = ::toggleStar,
                                            message = contactsMessage,
                                            onContactAction = ::onContactAction,
                                        )
                                    }
                                }
                            }
                            Screen.SETTINGS -> SpamSettingsScreen(
                                settings = settings,
                                blockListSize = blockRules.size,
                                onSettingsChange = ::updateSettings,
                                onOpenBlockList = { screen = Screen.BLOCK_LIST },
                                onBack = { screen = Screen.TABS },
                                roleHeld = screeningRoleHeld,
                                onOpenUnknownCallers = { screen = Screen.UNKNOWN_CALLERS },
                                onOpenCheckedCalls = { screen = Screen.SPAM },
                                announce = announce,
                                announceMessage = announceMessage,
                                onAnnounceModeChange = { mode ->
                                    announceMessage = null
                                    if (mode == AnnounceMode.OFF || hasAnnouncePermissions()) {
                                        updateAnnounce(announce.copy(mode = mode))
                                    } else {
                                        pendingAnnounceMode = mode
                                        requestAnnouncePermissions.launch(ANNOUNCE_PERMISSIONS)
                                    }
                                },
                                onQuietDuringDndChange = { updateAnnounce(announce.copy(quietDuringDnd = it)) },
                                onRepeatChange = { updateAnnounce(announce.copy(repeat = it)) },
                                onTestAnnouncement = ::testAnnouncement,
                                isPhoneApp = phoneAppRoleHeld,
                                onMakePhoneApp = {
                                    requestPhoneAppRole.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                                },
                                phoneAppDenied = phoneAppDenied,
                                onOpenSystemSetting = ::openSystemSetting,
                                ringSettings = ringSettings,
                                onRingSettingsChange = {
                                    ringSettings = it
                                    store.saveRingSettings(it)
                                },
                                keypadTones = keypadTones,
                                onKeypadTonesChange = {
                                    keypadTones = it
                                    store.saveKeypadTones(it)
                                },
                            )
                            Screen.UNKNOWN_CALLERS -> UnknownCallersScreen(
                                settings = settings,
                                onSettingsChange = ::updateSettings,
                                onBack = { screen = Screen.SETTINGS },
                            )
                            Screen.SPAM -> SpamProtectionScreen(
                                roleHeld = screeningRoleHeld,
                                recentCalls = recentCalls,
                                observeOnly = settings.observeOnly,
                                blockRules = blockRules,
                                onEnable = enableScreening,
                                onOpenSettings = openSettings,
                                onBlock = { addRule(BlockRule.Number(it)) },
                                onUnblock = ::removeNumber,
                                onBack = { screen = Screen.SETTINGS },
                                onNumberAction = ::onNumberAction,
                                statusExplained = spamStatusExplained,
                                onStatusExplained = {
                                    spamStatusExplained = true
                                    tipsPrefs.edit { putBoolean(SPAM_STATUS_EXPLAINED, true) }
                                },
                            )
                            Screen.DIALPAD -> DialpadScreen(
                                number = dialNumber,
                                onNumberChange = { dialNumber = it },
                                contacts = contacts,
                                onCall = ::call,
                                onBack = { screen = Screen.TABS },
                                onVoicemail = { call(VOICEMAIL) },
                                onKeyTone = ::playKeyTone,
                                onNumberAction = ::onNumberAction,
                            )
                            Screen.BLOCK_LIST -> BlockListScreen(
                                rules = blockRules,
                                onAdd = ::addRule,
                                onRemove = { rule -> saveRules(blockRules - rule) },
                                onBack = { screen = Screen.SETTINGS },
                                sharedWithAndroid = phoneAppRoleHeld && systemBlockListSynced && !settings.observeOnly,
                            )
                            Screen.CONTACT -> {
                                val contact = contacts.firstOrNull { it.id == openContactId }
                                if (contact == null) {
                                    // Deleted or no longer visible: go back to the list.
                                    LaunchedEffect(Unit) { screen = Screen.TABS }
                                } else {
                                    ContactDetailScreen(
                                        contact = contact,
                                        dnd = dndCalls,
                                        onBack = { screen = Screen.TABS },
                                        onToggleStar = { toggleStar(contact) },
                                        onCall = ::call,
                                        onContactAction = ::onContactAction,
                                        isBlocked = { BlockList.match(blockRules, it) != null },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_CALL, pendingCall)
        outState.putParcelable(STATE_VOICEMAIL_ACCOUNT, voicemailAccount)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRequest(intent)
    }

    /**
     * Tapping the voicemail notification calls voicemail; tapping the missed-call notification
     * opens Recents; a dial request opens the dialpad,
     * or Contacts searched for a name when it carries one instead of a number.
     */
    private fun handleRequest(intent: Intent?, recreated: Boolean = false) {
        if (intent?.component?.className == VoicemailNotifier.TAP_ALIAS) {
            // Reopening the app from the Recents screen replays this intent; that's not a tap.
            val fromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
            if (!recreated && !fromHistory) voicemailTapped(intent)
            return
        }
        val search = ContactSearchRequest.query(
            intent?.action,
            hasNumber = intent?.data != null,
            query = intent?.getStringExtra(ContactSearchRequest.EXTRA_CONTACT_QUERY),
        )
        if (CallHistoryRequest.matches(intent?.action, intent?.type, intent?.dataString)) {
            openRecents = true
        } else if (search != null) {
            incomingSearch = search
        } else {
            dialRequest(intent)?.let { incomingDial = it }
        }
    }

    /**
     * The voicemail notification was tapped: call voicemail, the same as holding 1 on the
     * dialpad, or open voicemail settings when the phone doesn't know the number yet.
     */
    private fun voicemailTapped(intent: Intent) {
        intent.getStringExtra(VoicemailNotifier.EXTRA_SIM_KEY)?.let { VoicemailNotifier(this).dismissed(it) }
        if (intent.getBooleanExtra(VoicemailNotifier.EXTRA_SETUP_NEEDED, false)) {
            openSystemSetting(SystemSetting.VOICEMAIL)
        } else {
            voicemailAccount = VoicemailReceiver.parcelable(
                intent,
                VoicemailNotifier.EXTRA_ACCOUNT,
                PhoneAccountHandle::class.java,
            )
            // Same path as holding 1 on the dialpad, including asking to make calls the first time.
            call(VOICEMAIL)
        }
    }

    /** Clears Android's missed-call notification and marks those calls as seen. */
    @SuppressLint("MissingPermission") // Allowed for the default phone app, checked first.
    private fun clearMissedCalls() {
        if (!phoneAppRoleHeld) return
        try {
            getSystemService(TelecomManager::class.java).cancelMissedCallsNotification()
        } catch (e: SecurityException) {
            // No longer the phone app; Android keeps its notification.
        }
    }

    /**
     * The number in a "dial this" request from another app or a tel: link, or "" for an empty
     * dialpad; null when the app was simply opened.
     */
    private fun dialRequest(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_DIAL && intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return ""
        if (data.scheme != PhoneAccount.SCHEME_TEL) return ""
        return Dialpad.clean(data.schemeSpecificPart.orEmpty())
    }

    /** The dialpad's beep for [key], like the stock dialer. Quiet on silent or vibrate. */
    private fun playKeyTone(key: Char) {
        if (!keypadTones) return
        if (getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val tone = when (key) {
            in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (key - '0')
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        try {
            val generator = toneGenerator ?: ToneGenerator(AudioManager.STREAM_DTMF, KEY_TONE_VOLUME).also { toneGenerator = it }
            generator.startTone(tone, KEY_TONE_MILLIS)
        } catch (e: RuntimeException) {
            // No tone hardware free right now; the key still works.
        }
    }

    override fun onDestroy() {
        toneGenerator?.release()
        toneGenerator = null
        super.onDestroy()
    }

    private fun openCallScreen() = startActivity(InCallActivity.intent(this))

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        refresh()
    }

    private fun refresh() {
        val roles = getSystemService(RoleManager::class.java)
        screeningRoleHeld = roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        phoneAppRoleHeld = roles.isRoleHeld(RoleManager.ROLE_DIALER)
        recentCalls = ScreeningLog(this).read()
        settings = store.settings()
        blockRules = store.blockRules()
        syncWithSystemBlockList()
        announce = store.announceSettings()
        keypadTones = store.keypadTones()
        ringSettings = store.ringSettings()
        refreshContacts()
        // Every time the app comes back, so Recents shows new calls and current contact names,
        // and an access that's already allowed (it survives updates) is never asked for again.
        refreshCallLog()
        if (announce.mode != AnnounceMode.OFF && !hasAnnouncePermissions()) {
            announceMessage = "Announcing is on, but Phone, Call log or Contacts access was turned off. " +
                "Choose Announce again to allow it."
        }
    }

    private fun refreshContacts() {
        dndCalls = contactsRepo.dndCalls()
        contactsAccess = contactsRepo.hasAccess()
        if (!contactsAccess) {
            contacts = emptyList()
            return
        }
        lifecycleScope.launch {
            contacts = withContext(Dispatchers.IO) {
                try {
                    contactsRepo.load()
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }
    }

    /** The Do Not Disturb tip on Favorites was closed or acted on: from now on it's a one-line chip. */
    private fun markDndExplained() {
        dndExplained = true
        tipsPrefs.edit { putBoolean(DND_EXPLAINED, true) }
    }

    /** Stars or unstars [contact]; [doneMessage], if given, is said once the change is stored. */
    private fun toggleStar(contact: Contact, doneMessage: String? = null) {
        val starred = !contact.starred
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { contactsRepo.setStarred(contact.id, starred) }
            if (saved) {
                contacts = ContactList.withStar(contacts, contact.id, starred)
                contactsMessage = null
                if (doneMessage != null) say(doneMessage)
            } else {
                contactsMessage = "Couldn't change favorites for ${contact.name}. If Contact Scopes is on " +
                    "for this app, turn it off so it can update your contacts."
            }
        }
    }

    /** Calls right away once allowed; asks for the "make phone calls" permission the first time. */
    private fun call(number: String) {
        if (caller.canCallDirectly()) {
            placeCall(number)
        } else {
            pendingCall = number
            requestCallPhone.launch(Manifest.permission.CALL_PHONE)
        }
    }

    /** The menus for a contact: edit it in the contacts app, or act on one of its numbers. */
    private fun onContactAction(action: NumberAction, contact: Contact, number: String?) {
        when {
            action == NumberAction.EDIT_CONTACT -> openOrSay(
                Intent(Intent.ACTION_EDIT, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.id))
                    // Come straight back here after saving.
                    .putExtra("finishActivityOnSaveCompleted", true),
                "No contacts app was found.",
            )
            action == NumberAction.REMOVE_FAVORITE -> if (contact.starred) {
                toggleStar(contact, doneMessage = "Removed from favorites. To undo, tap the star in Contacts.")
            }
            number != null -> onNumberAction(action, number)
        }
    }

    /** The tap-and-hold menus: paste, copy, add to contacts, text, edit before calling, or block. */
    private fun onNumberAction(action: NumberAction, number: String) {
        when (action) {
            NumberAction.PASTE -> {
                val pasted = Dialpad.clean(clipboardText(this).orEmpty())
                if (pasted.isEmpty()) say("There's no number to paste.") else incomingDial = pasted
            }
            NumberAction.COPY -> {
                copyNumber(this, number)
            }
            NumberAction.ADD_CONTACT -> openOrSay(
                Intent(Intent.ACTION_INSERT_OR_EDIT)
                    .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.PHONE, number),
                "No contacts app was found.",
            )
            NumberAction.MESSAGE -> openOrSay(
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)),
                "No messaging app was found.",
            )
            NumberAction.EDIT -> incomingDial = number
            NumberAction.UNBLOCK -> removeNumber(number)
            NumberAction.BLOCK -> {
                addRule(BlockRule.Number(number))
                say("Blocked. To undo, open Settings, Block list.")
            }
            // Handled by onContactAction or the Favorites screen, which know the contact.
            NumberAction.EDIT_CONTACT, NumberAction.OPEN_CONTACT, NumberAction.REMOVE_FAVORITE -> Unit
        }
    }

    private fun openOrSay(intent: Intent, failure: String) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            say(failure)
        }
    }

    private fun say(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun placeCall(number: String) {
        val result = if (number == VOICEMAIL) {
            caller.callVoicemail(voicemailAccount).also { voicemailAccount = null }
        } else {
            caller.call(number)
        }
        val message = if (result == CallStart.FAILED) "No phone app was found to place the call." else null
        callMessage = message
        contactsMessage = message
    }

    private fun refreshCallLog() {
        callLogAccess = callLogRepo.hasAccess()
        if (!callLogAccess) {
            callGroups = emptyList()
            return
        }
        lifecycleScope.launch {
            val calls = withContext(Dispatchers.IO) {
                try {
                    callLogRepo.load()
                } catch (e: Exception) {
                    emptyList()
                }
            }
            callGroups = CallHistory.group(calls, ZoneId.systemDefault())
        }
    }

    private fun openDndSettings() = openFirst(Intent("android.settings.ZEN_MODE_SETTINGS"))

    /** Opens one of Android's settings screens; falls back to call settings, then Settings. */
    private fun openSystemSetting(setting: SystemSetting) {
        val intent = when (setting) {
            SystemSetting.SOUND -> Intent(Settings.ACTION_SOUND_SETTINGS)
            SystemSetting.CALLS -> Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)
            SystemSetting.VOICEMAIL -> Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL)
            SystemSetting.ACCESSIBILITY -> Intent(TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS)
            SystemSetting.TTS -> Intent("com.android.settings.TTS_SETTINGS")
            SystemSetting.APP_INFO ->
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        }
        openFirst(intent, Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS))
    }

    private fun openFirst(vararg preferred: Intent) {
        val intents = preferred.toList() + Intent(Settings.ACTION_SETTINGS)
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                // Try the next one.
            }
        }
    }

    private fun updateAnnounce(newSettings: AnnounceSettings) {
        announce = newSettings
        store.saveAnnounceSettings(newSettings)
    }

    private fun hasAnnouncePermissions() = ANNOUNCE_PERMISSIONS.all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private fun testAnnouncement() {
        announceMessage = "Playing a test announcement…"
        CallAnnouncer.speak(this, Announcement.text("Mom", null, null)) { spoke ->
            announceMessage = if (spoke) {
                null
            } else {
                "No text-to-speech voice is installed. Install one such as RHVoice or eSpeak NG " +
                    "from F-Droid, then choose it in Settings, Accessibility, Text-to-speech output."
            }
        }
    }

    private fun updateSettings(newSettings: SpamSettings) {
        val startedBlocking = settings.observeOnly && !newSettings.observeOnly
        settings = newSettings
        store.saveSettings(newSettings)
        if (startedBlocking) syncWithSystemBlockList()
    }

    private fun addRule(rule: BlockRule) {
        if (rule !in blockRules) saveRules(blockRules + rule)
    }

    /** Removes exact-number rules for this caller, whatever formatting they were saved with. */
    private fun removeNumber(number: String) {
        val target = PhoneNumbers.normalize(number)
        saveRules(blockRules.filterNot { it is BlockRule.Number && PhoneNumbers.normalize(it.number) == target })
    }

    private fun saveRules(rules: List<BlockRule>) {
        val change = BlockSync.change(blockRules, rules)
        blockRules = rules
        store.saveBlockRules(rules)
        // As the phone app, exact numbers also go on Android's own block list (not in observe
        // only mode, where every call still rings).
        if (phoneAppRoleHeld && (change.added.isNotEmpty() || change.removed.isNotEmpty())) {
            val enforce = !settings.observeOnly
            lifecycleScope.launch(Dispatchers.IO) {
                if (!systemBlockList.isAvailable()) return@launch
                if (enforce) change.added.forEach(systemBlockList::add)
                change.removed.forEach(systemBlockList::remove)
            }
        }
    }

    /**
     * Makes this app's exact numbers and Android's block list match, both ways, so numbers
     * blocked before (in the stock phone app) show up here and vice versa. In observe-only
     * mode nothing is sent to Android, since those calls are meant to keep ringing.
     */
    private fun syncWithSystemBlockList() {
        if (!phoneAppRoleHeld) return
        val enforce = !settings.observeOnly
        lifecycleScope.launch {
            val fromAndroid = withContext(Dispatchers.IO) {
                if (!systemBlockList.isAvailable()) return@withContext null
                val plan = BlockSync.plan(blockRules, systemBlockList.numbers())
                if (enforce) plan.toAndroid.forEach(systemBlockList::add)
                plan.toApp
            } ?: return@launch
            systemBlockListSynced = true
            if (fromAndroid.isNotEmpty()) {
                val merged = blockRules + fromAndroid.map { BlockRule.Number(it) }
                blockRules = merged
                store.saveBlockRules(merged)
            }
        }
    }

    private companion object {
        const val DND_EXPLAINED = "dnd_explained"
        const val SPAM_STATUS_EXPLAINED = "spam_status_explained"
    }
}
