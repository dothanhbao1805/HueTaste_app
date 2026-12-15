package com.example.huetaste.feature.main

import androidx.core.os.bundleOf
import com.base.common.base.LsDialog
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.databinding.DialogLunarNoticeBinding
import com.example.huetaste.domain.model.DeviceDay

class LunarNoticeDialog : LsDialog<DialogLunarNoticeBinding>(DialogLunarNoticeBinding::inflate) {
    override fun isFull() = false

    override fun onViewCreated() {
        val titleRes = when (requireArguments().getInt(DAY)) {
            1 -> R.string.lunar_first_day
            15 -> R.string.lunar_full_moon
            else -> R.string.lunar_special_day
        }
        binding.title.setText(titleRes)
        binding.confirmButton.clicks { dismiss() }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setDimAmount(0.52f)
        // A dialog can be restored by FragmentManager on a later day.
        if (DeviceDay.today().isoDate != requireArguments().getString(DATE)) dismiss()
    }

    companion object {
        const val TAG = "lunar_notice"
        private const val DAY = "day"
        private const val DATE = "date"

        fun create(day: Int, date: String) = LunarNoticeDialog().apply {
            arguments = bundleOf(DAY to day, DATE to date)
        }
    }
}
