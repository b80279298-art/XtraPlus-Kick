package com.github.andreyasadchy.xtra.kick.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.ItemKickCategoryBinding
import com.github.andreyasadchy.xtra.databinding.ItemKickChatMessageBinding
import com.github.andreyasadchy.xtra.databinding.ItemKickFollowAvatarBinding
import com.github.andreyasadchy.xtra.databinding.ItemKickFollowedBinding
import com.github.andreyasadchy.xtra.databinding.ItemKickStreamBinding
import com.github.andreyasadchy.xtra.kick.follow.KickFollowedChannel
import com.github.andreyasadchy.xtra.kick.model.KickCategory
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickStream

object KickGrid {
    /** Responsive column count: ~260dp cards on mobile, more on TV widths. */
    fun spanCount(context: android.content.Context): Int {
        val widthDp = context.resources.displayMetrics.widthPixels /
            context.resources.displayMetrics.density
        val columns = (widthDp / 270f).toInt()
        return columns.coerceIn(1, 4)
    }
}

class KickStreamAdapter(
    private val onClick: (KickStream) -> Unit,
    private val onChatClick: ((KickStream) -> Unit)? = null,
) : ListAdapter<KickStream, KickStreamAdapter.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<KickStream>() {
        override fun areItemsTheSame(oldItem: KickStream, newItem: KickStream) =
            oldItem.slug == newItem.slug && oldItem.streamId == newItem.streamId

        override fun areContentsTheSame(oldItem: KickStream, newItem: KickStream) = oldItem == newItem
    }

    inner class ViewHolder(private val binding: ItemKickStreamBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KickStream) {
            with(binding) {
                KickUi.loadImage(kickThumbnail, item.thumbnailUrl)
                KickUi.loadCircleImage(kickAvatar, item.avatarUrl)
                kickChannelName.text = item.username
                kickTitle.text = item.title.orEmpty()
                kickCategory.text = item.categoryName.orEmpty()
                kickViewers.text = item.contextSuffix(root.context, item.viewers)
                kickLiveBadge.isVisible = item.isLive
                kickViewers.isVisible = item.isLive && item.viewers > 0
                root.setOnClickListener { onClick(item) }
                kickChatButton.isVisible = onChatClick != null
                kickChatButton.setOnClickListener { onChatClick?.invoke(item) }
            }
        }
    }

    private fun KickStream.contextSuffix(context: android.content.Context, viewers: Int): String =
        "${KickUi.formatViewers(viewers)} ${context.getString(R.string.kick_viewers_suffix)}"

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return ViewHolder(ItemKickStreamBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))
}

class KickCategoryAdapter(
    private val onClick: (KickCategory) -> Unit,
) : ListAdapter<KickCategory, KickCategoryAdapter.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<KickCategory>() {
        override fun areItemsTheSame(oldItem: KickCategory, newItem: KickCategory) = oldItem.slug == newItem.slug
        override fun areContentsTheSame(oldItem: KickCategory, newItem: KickCategory) = oldItem == newItem
    }

    inner class ViewHolder(private val binding: ItemKickCategoryBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KickCategory) {
            with(binding) {
                KickUi.loadImage(kickCategoryImage, item.imageUrl)
                kickCategoryName.text = item.name
                kickCategoryViewers.text =
                    "${KickUi.formatViewers(item.viewers)} ${root.context.getString(R.string.kick_viewers_suffix)}"
                root.setOnClickListener { onClick(item) }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return ViewHolder(ItemKickCategoryBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))
}

class KickChatAdapter : ListAdapter<KickChatMessage, KickChatAdapter.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<KickChatMessage>() {
        override fun areItemsTheSame(oldItem: KickChatMessage, newItem: KickChatMessage) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: KickChatMessage, newItem: KickChatMessage) = oldItem == newItem
    }

    inner class ViewHolder(private val binding: ItemKickChatMessageBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KickChatMessage) {
            with(binding) {
                if (item.system) {
                    listOf(kickBadge1, kickBadge2, kickBadge3).forEach { it.isVisible = false }
                    kickSender.isVisible = false
                    kickMessage.setTextColor(kickMessage.context.getColorCompatSecondary())
                    kickMessage.text = item.content
                    return
                }
                val badgeViews = listOf(kickBadge1, kickBadge2, kickBadge3)
                badgeViews.forEachIndexed { index, image ->
                    val badge = item.badges.getOrNull(index)
                    image.isVisible = badge?.imageUrl != null
                    if (badge?.imageUrl != null) KickUi.loadImage(image, badge.imageUrl)
                }
                kickSender.isVisible = true
                kickSender.text = item.senderUsername.orEmpty()
                val color = item.senderColor?.let {
                    try {
                        Color.parseColor(it)
                    } catch (e: Exception) {
                        null
                    }
                }
                kickSender.setTextColor(color ?: kickSender.context.getColorCompatPrimary())
                kickMessage.setTextColor(kickMessage.context.getColorCompatPrimary())
                KickEmoteText.render(kickMessage.context, item.content, kickMessage)
            }
        }
    }

    private fun android.content.Context.getColorCompatPrimary(): Int = themedColor(android.R.attr.textColorPrimary)

    private fun android.content.Context.getColorCompatSecondary(): Int = themedColor(android.R.attr.textColorSecondary)

    private fun android.content.Context.themedColor(attr: Int): Int {
        val typed = obtainStyledAttributes(intArrayOf(attr))
        val color = typed.getColor(0, Color.WHITE)
        typed.recycle()
        return color
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return ViewHolder(ItemKickChatMessageBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))
}

/** One followed channel as shown in the home strip / followed screen. */
data class KickFollowUi(
    val followed: KickFollowedChannel,
    val channel: KickChannel? = null,
) {
    val slug: String get() = followed.slug
    val isLive: Boolean get() = channel?.isLive == true
}

/** Horizontal strip of followed channels on the Kick home (live ones first, with viewers). */
class KickFollowStripAdapter(
    private val onClick: (KickFollowUi) -> Unit,
) : ListAdapter<KickFollowUi, KickFollowStripAdapter.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<KickFollowUi>() {
        override fun areItemsTheSame(oldItem: KickFollowUi, newItem: KickFollowUi) = oldItem.slug == newItem.slug
        override fun areContentsTheSame(oldItem: KickFollowUi, newItem: KickFollowUi) = oldItem == newItem
    }

    inner class ViewHolder(private val binding: ItemKickFollowAvatarBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KickFollowUi) {
            with(binding) {
                KickUi.loadCircleImage(kickFollowAvatar, item.channel?.avatarUrl ?: item.followed.avatarUrl)
                kickFollowName.text = item.channel?.username ?: item.followed.username
                if (item.isLive) {
                    kickFollowLive.isVisible = true
                    kickFollowLive.text = "${kickFollowLive.context.getString(R.string.kick_live)} · ${
                        KickUi.formatViewers(item.channel!!.viewers)
                    }"
                } else {
                    kickFollowLive.isVisible = false
                }
                root.setOnClickListener { onClick(item) }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return ViewHolder(ItemKickFollowAvatarBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))
}

/** Full list on the Kick follows screen: channel page on tap, Watch when live, Unfollow button. */
class KickFollowedAdapter(
    private val onOpen: (KickFollowUi) -> Unit,
    private val onWatch: (KickChannel) -> Unit,
    private val onUnfollow: (KickFollowedChannel) -> Unit,
) : ListAdapter<KickFollowUi, KickFollowedAdapter.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<KickFollowUi>() {
        override fun areItemsTheSame(oldItem: KickFollowUi, newItem: KickFollowUi) = oldItem.slug == newItem.slug
        override fun areContentsTheSame(oldItem: KickFollowUi, newItem: KickFollowUi) = oldItem == newItem
    }

    inner class ViewHolder(private val binding: ItemKickFollowedBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KickFollowUi) {
            with(binding) {
                KickUi.loadCircleImage(kickFollowedAvatar, item.channel?.avatarUrl ?: item.followed.avatarUrl)
                kickFollowedName.text = item.channel?.username ?: item.followed.username
                val channel = item.channel
                kickFollowedStatus.text = when {
                    channel == null -> root.context.getString(R.string.kick_loading_error)
                    channel.isLive -> "${root.context.getString(R.string.kick_live)} · ${
                        KickUi.formatViewers(channel.viewers)
                    } ${root.context.getString(R.string.kick_viewers_suffix)}"
                    else -> root.context.getString(R.string.kick_offline)
                }
                kickFollowedWatch.isVisible = channel?.isLive == true
                kickFollowedWatch.setOnClickListener { channel?.let(onWatch) }
                kickFollowedUnfollow.setOnClickListener { onUnfollow(item.followed) }
                root.setOnClickListener { onOpen(item) }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return ViewHolder(ItemKickFollowedBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))
}
