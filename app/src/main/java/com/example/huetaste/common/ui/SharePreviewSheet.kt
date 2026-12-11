package com.example.huetaste.common.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import com.base.common.base.LsBottomSheet
import com.base.common.extension.clicks
import com.base.common.extension.makeToast
import com.example.huetaste.R
import com.example.huetaste.common.extension.applySheetHeight
import com.example.huetaste.common.extension.startShareText
import com.example.huetaste.databinding.SheetSharePreviewBinding

class SharePreviewSheet :
    LsBottomSheet<SheetSharePreviewBinding>(SheetSharePreviewBinding::inflate) {

    override fun isFull(): Boolean = false
    override fun isAdjustResize(): Boolean = false

    override fun onViewCreated() {
        val title = requireNotNull(requireArguments().getString(KEY_TITLE))
        val text = requireNotNull(requireArguments().getString(KEY_TEXT))
        val heading = text.lineSequence().first()

        binding.root.applySheetHeight()
        binding.shareTitle.text = title
        binding.sharePreviewText.text = text
        binding.shareCloseButton.clicks { dismiss() }
        binding.shareCopyButton.clicks {
            val context = requireContext()
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@clicks
            clipboard.setPrimaryClip(ClipData.newPlainText(heading, text))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                context.makeToast(R.string.share_text_copied)
            }
        }
        binding.shareChooseAppButton.clicks {
            val context = requireContext()
            try {
                context.startShareText(text, title)
            } catch (_: ActivityNotFoundException) {
                context.makeToast(R.string.share_no_app)
            }
        }
    }

    companion object {
        private const val TAG = "share_preview"
        private const val KEY_TITLE = "title"
        private const val KEY_TEXT = "text"

        fun show(fragmentManager: FragmentManager, title: String, text: String) {
            if (fragmentManager.isStateSaved || fragmentManager.findFragmentByTag(TAG) != null) return
            SharePreviewSheet().apply {
                arguments = bundleOf(KEY_TITLE to title, KEY_TEXT to text)
            }.showNow(fragmentManager, TAG)
        }
    }
}
