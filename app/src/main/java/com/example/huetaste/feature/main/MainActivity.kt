package com.example.huetaste.feature.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewpager2.widget.ViewPager2
import com.base.common.base.LsActivity
import com.base.common.base.LsPageAdapter
import com.base.common.widget.scale.PushDownAnim
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.common.extension.scrollFocusedIntoView
import com.example.huetaste.common.extension.startAiChatActivity
import com.example.huetaste.common.extension.startLoginActivity
import com.example.huetaste.databinding.ActivityMainBinding
import com.example.huetaste.domain.model.DeviceDay
import com.example.huetaste.domain.model.AuthState
import com.example.huetaste.domain.usecase.LunarNoticeUseCase
import com.example.huetaste.domain.usecase.ClaimNotificationPromptUseCase
import com.example.huetaste.domain.usecase.GetAuthStateUseCase
import com.example.huetaste.feature.home.HomeSuggestionsFragment
import com.example.huetaste.feature.notifications.NotificationScheduler
import com.example.huetaste.feature.search.SearchFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : LsActivity<ActivityMainBinding>(ActivityMainBinding::inflate) {
    @Inject lateinit var lunarNotice: LunarNoticeUseCase
    @Inject lateinit var getAuthState: GetAuthStateUseCase
    @Inject lateinit var claimNotificationPrompt: ClaimNotificationPromptUseCase

    // Refusing only keeps notifications out of the status bar; the bell and the list still show them.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            selectMenuItem(position)
        }
    }
    private val suggestionsBackStackListener = FragmentManager.OnBackStackChangedListener {
        updateSuggestionsVisibility(supportFragmentManager.findFragmentByTag(HOME_SUGGESTIONS)?.isAdded == true)
    }

    override fun viewCreated() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // LsActivity already positions the bar above the navigationBar Guideline.
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNavigation) { _, insets -> insets }
        binding.viewPager.adapter = LsPageAdapter(supportFragmentManager, lifecycle).apply {
            addFragments(*MainTab.entries.map { it.createFragment() }.toTypedArray())
        }
        binding.viewPager.offscreenPageLimit = MainTab.entries.size - 1
        // Tabs change only through the bottom navigation, not by horizontal swipe.
        binding.viewPager.isUserInputEnabled = false
        binding.viewPager.registerOnPageChangeCallback(pageCallback)
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val tab = MainTab.entries.firstOrNull { it.menuItemId == item.itemId }
                ?: return@setOnItemSelectedListener false
            if (binding.viewPager.currentItem != tab.ordinal) {
                binding.viewPager.setCurrentItem(tab.ordinal, true)
            }
            true
        }
        // Menu items are inflated by BottomNavigationView, so they get the press animation directly; their click
        // handling stays with the menu.
        MainTab.entries.forEach { tab ->
            binding.bottomNavigation.findViewById<View>(tab.menuItemId)?.let(PushDownAnim::setPushDownAnimTo)
        }
        // The AI assistant is its own Activity, not a tab.
        binding.centerAiButton.clicks { startAiChatActivity() }
        selectMenuItem(binding.viewPager.currentItem)
        supportFragmentManager.addOnBackStackChangedListener(suggestionsBackStackListener)
        suggestionsBackStackListener.onBackStackChanged()
        returnToLoginWhenSessionEnds()
        observeLunarNotice()
    }

    private fun observeLunarNotice() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val today = DeviceDay.today()
                val day = today.lunarDay
                if (day != 1 && day != 15) return@repeatOnLifecycle
                val manager = supportFragmentManager
                if (manager.findFragmentByTag(LunarNoticeDialog.TAG) != null) return@repeatOnLifecycle
                if (lunarNotice.wasShown(today.isoDate) || manager.isStateSaved || isFinishing) {
                    return@repeatOnLifecycle
                }
                LunarNoticeDialog.create(day, today.isoDate).showNow(manager, LunarNoticeDialog.TAG)
                lunarNotice.markShown(today.isoDate)
            }
        }
    }

    fun showHomeSuggestions() {
        if (binding.homeSuggestionsContainer.isVisible || supportFragmentManager.isStateSaved) return
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .add(R.id.homeSuggestionsContainer, HomeSuggestionsFragment(), HOME_SUGGESTIONS)
            .addToBackStack(HOME_SUGGESTIONS)
            .commit()
        updateSuggestionsVisibility(true)
    }

    override fun handleBackPressed() {
        if (binding.homeSuggestionsContainer.isVisible) closeHomeSuggestions()
        else super.handleBackPressed()
    }

    private fun closeHomeSuggestions() {
        if (binding.homeSuggestionsContainer.isVisible && !supportFragmentManager.isStateSaved) {
            supportFragmentManager.popBackStack(HOME_SUGGESTIONS, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
    }

    private fun updateSuggestionsVisibility(show: Boolean) = with(binding) {
        homeSuggestionsContainer.isVisible = show
        viewPager.isInvisible = show
        bottomBar.isInvisible = show
        centerAiButton.isInvisible = show
    }

    override fun onKeyboardHeightChanged(keyboardHeight: Int) {
        // From Android 11 the window no longer resizes for the keyboard: the pages end above it, so a field in a
        // page (such as Home's note) is never behind it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val covered = keyboardHeight - navigationBarHeight - binding.bottomBar.height
            binding.viewPager.updatePadding(bottom = covered.coerceAtLeast(0))
        }
        if (keyboardHeight > 0) binding.viewPager.scrollFocusedIntoView()
    }

    /**
     * A signed-in user whose session the backend no longer accepts (the refresh token expired or the account was
     * blocked) goes back to the login. The state is read again whenever the screen starts, since the session may
     * have ended while another screen was on top.
     */
    private fun returnToLoginWhenSessionEnds() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                when (getAuthState()) {
                    AuthState.SIGNED_OUT -> {
                        openLogin()
                        return@repeatOnLifecycle
                    }
                    AuthState.SIGNED_IN -> startNotifications()
                    AuthState.GUEST -> Unit
                }
                getAuthState.observe().collect { state -> if (state == AuthState.SIGNED_OUT) openLogin() }
            }
        }
    }

    /** Checks for notifications now and every 15 minutes; the permission is asked for once, on Android 13 and later. */
    private suspend fun startNotifications() {
        NotificationScheduler.start(this)
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted && claimNotificationPrompt()) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openLogin() {
        NotificationScheduler.stop(this)
        startLoginActivity()
        finish()
    }

    /** Shows [tab] as if its bottom bar item was tapped, for screens that lead to another tab. */
    fun selectTab(tab: MainTab) {
        closeHomeSuggestions()
        binding.bottomNavigation.selectedItemId = tab.menuItemId
    }

    /** A category tapped on Home: the Search tab shows that category's dishes. */
    fun showSearchCategory(categoryId: String) {
        supportFragmentManager.setFragmentResult(
            SearchFragment.REQUEST_CATEGORY,
            bundleOf(SearchFragment.RESULT_CATEGORY_ID to categoryId),
        )
        selectTab(MainTab.SEARCH)
    }

    /** A screen above asked for a tab through [newTabIntent]; CLEAR_TOP has already closed it. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tab = intent.getStringExtra(EXTRA_TAB)?.let { name -> MainTab.entries.firstOrNull { it.name == name } }
        if (tab != null) selectTab(tab)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        selectMenuItem(binding.viewPager.currentItem)
    }

    private fun selectMenuItem(position: Int) {
        val itemId = MainTab.entries[position].menuItemId
        if (binding.bottomNavigation.selectedItemId != itemId) {
            binding.bottomNavigation.selectedItemId = itemId
        }
    }

    override fun onDestroy() {
        supportFragmentManager.removeOnBackStackChangedListener(suggestionsBackStackListener)
        binding.bottomNavigation.setOnItemSelectedListener(null)
        binding.viewPager.unregisterOnPageChangeCallback(pageCallback)
        super.onDestroy()
    }

    companion object {
        /** Opens the main screen as the only screen, after the launch screen or a successful login. */
        fun newRootIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        /** Brings the running main screen back on [tab], closing the screens opened above it. */
        fun newTabIntent(context: Context, tab: MainTab): Intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_TAB, tab.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        private const val EXTRA_TAB = "tab"
        private const val HOME_SUGGESTIONS = "home_suggestions"
    }
}
