package com.example.huetaste.feature.home

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.DiffUtil
import com.base.common.base.LsListAdapter
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.common.extension.formatPriceRange
import com.example.huetaste.common.extension.loadWithShimmer
import com.example.huetaste.databinding.ItemHomeDishCardBinding

/** Shows the same suggested dishes in the Home carousel and the full-width list. */
class HomeDishAdapter(
    private val onDishClick: (HomeDishItem) -> Unit,
    private val onFavoriteClick: (HomeDishItem) -> Unit,
    private val fullWidth: Boolean = false,
) : LsListAdapter<HomeDishItem, ItemHomeDishCardBinding>(
    DiffCallback,
    { inflater, parent, attach ->
        ItemHomeDishCardBinding.inflate(inflater, parent, attach).apply {
            if (fullWidth) {
                root.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    marginEnd = 0
                }
                dishName.maxLines = 2
                dishReason.maxLines = Int.MAX_VALUE
                val resources = root.resources
                val buttonSize = resources.getDimensionPixelSize(R.dimen._48dp)
                val buttonPadding = resources.getDimensionPixelSize(R.dimen._12dp)
                favoriteButton.updateLayoutParams {
                    width = buttonSize
                    height = buttonSize
                }
                favoriteButton.updatePadding(
                    left = buttonPadding,
                    top = buttonPadding,
                    right = buttonPadding,
                    bottom = buttonPadding,
                )
            }
        }
    },
) {

    override fun bindItem(item: HomeDishItem, binding: ItemHomeDishCardBinding, position: Int) = with(binding) {
        val context = root.context
        dishImage.contentDescription = item.dish.name
        dishImage.loadWithShimmer(item.dish.imageUrl)

        matchBadge.isVisible = item.matchPercent != null
        matchIcon.setImageResource(matchIconFor(position))
        matchText.text = item.matchPercent?.let { context.getString(R.string.home_match_format, it) }

        favoriteButton.isVisible = item.canFavorite
        favoriteButton.isSelected = item.isFavorite
        favoriteButton.contentDescription = if (item.isFavorite) {
            context.getString(R.string.favorites_remove_cd, item.dish.name)
        } else {
            context.getString(R.string.home_add_favorite)
        }
        favoriteButton.clicks { onFavoriteClick(item) }

        val missingTextVisibility = if (fullWidth) View.GONE else View.INVISIBLE
        categoryTag.visibility = if (item.categoryName == null) missingTextVisibility else View.VISIBLE
        categoryTag.text = item.categoryName
        dishName.text = item.dish.name
        dishReason.visibility = if (item.reason == null) missingTextVisibility else View.VISIBLE
        dishReason.text = item.reason

        val price = context.formatPriceRange(item.dish.priceFrom, item.dish.priceTo)
        dishPrice.visibility = if (price == null) missingTextVisibility else View.VISIBLE
        dishPrice.text = price

        root.clicks { onDishClick(item) }
    }

    private fun matchIconFor(position: Int) = when (position) {
        0 -> R.drawable.ic_fire
        1 -> R.drawable.ic_thumb_up
        else -> R.drawable.ic_auto_awesome
    }

    private object DiffCallback : DiffUtil.ItemCallback<HomeDishItem>() {
        override fun areItemsTheSame(oldItem: HomeDishItem, newItem: HomeDishItem) = oldItem.dish.id == newItem.dish.id
        override fun areContentsTheSame(oldItem: HomeDishItem, newItem: HomeDishItem) = oldItem == newItem
    }
}
