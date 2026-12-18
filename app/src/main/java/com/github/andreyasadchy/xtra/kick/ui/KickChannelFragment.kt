package com.github.andreyasadchy.xtra.kick.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickChannelBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.follow.KickFollowStore
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.player.KickPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Kick channel page: avatar, live state, title, category, viewers,
 * followers, Watch (existing player) and Chat (independent Kick chat).
 */
class KickChannelFragment : Fragment() {

    private var _binding: FragmentKickChannelBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private var channel: KickChannel? = null
    private var loadJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickChannelBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val slug = arguments?.getString(KEY_SLUG).orEmpty()
        binding.kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.kickToolbar.title = slug
        binding.kickWatchButton.setOnClickListener { watch() }
        binding.kickChatButton.setOnClickListener { openChat() }
        binding.kickFollowButton.setOnClickListener { toggleFollow() }
        load(slug)
    }

    private fun load(slug: String) {
        binding.kickProgress.isVisible = true
        binding.kickErrorText.isVisible = false
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = api.channel(slug)
                channel = result
                bind(result)
            } catch (e: KickApi.ChannelNotFound) {
                binding.kickErrorText.text = getString(R.string.kick_channel_not_found)
                binding.kickErrorText.isVisible = true
            } catch (e: Exception) {
                binding.kickErrorText.text = e.message ?: getString(R.string.kick_loading_error)
                binding.kickErrorText.isVisible = true
            } finally {
                binding.kickProgress.isVisible = false
            }
        }
    }

    private fun bind(channel: KickChannel) {
        with(binding) {
            kickToolbar.title = channel.username
            KickUi.loadImage(kickThumb, channel.thumbnailUrl)
            KickUi.loadCircleImage(kickAvatar, channel.avatarUrl)
            kickName.text = channel.username
            kickFollowers.text = channel.followers?.let {
                "${KickUi.formatViewers(it)} ${getString(R.string.kick_followers_suffix)}"
            }.orEmpty()
            if (channel.isLive) {
                kickStatus.isVisible = true
                kickStatus.text = getString(R.string.kick_live)
                kickWatchButton.isEnabled = true
                kickWatchButton.text = getString(R.string.kick_watch)
            } else {
                kickStatus.isVisible = false
                kickWatchButton.isEnabled = false
                kickWatchButton.text = getString(R.string.kick_offline)
            }
            kickTitle.text = channel.title.orEmpty()
            kickTitle.isVisible = !channel.title.isNullOrBlank()
            val meta = listOfNotNull(
                channel.categoryName,
                if (channel.viewers > 0) "${KickUi.formatViewers(channel.viewers)} ${getString(R.string.kick_viewers_suffix)}" else null,
            ).joinToString(" · ")
            kickMeta.text = meta
            kickMeta.isVisible = meta.isNotBlank()
            kickBio.text = channel.bio.orEmpty()
            kickBio.isVisible = !channel.bio.isNullOrBlank()
            bindFollowButton()
            if (KickUi.isTv(requireContext())) {
                (if (channel.isLive) kickWatchButton else kickChatButton).requestFocus()
            }
        }
    }

    private fun watch() {
        val current = channel ?: return
        val context = requireContext()
        Toast.makeText(context, R.string.kick_opening_stream, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            // Always re-resolve: playback URLs are signed and short-lived.
            val fresh = try {
                api.channel(current.slug)
            } catch (e: Exception) {
                current
            }
            when (val result = KickPlayer.play(context, fresh)) {
                is KickPlayer.Result.Failed -> Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                KickPlayer.Result.Started -> Unit
            }
        }
    }

    private fun bindFollowButton() {
        val current = channel ?: return
        val following = KickFollowStore.isFollowing(requireContext(), current.slug)
        binding.kickFollowButton.text = getString(if (following) R.string.kick_following else R.string.kick_follow)
        binding.kickFollowButton.isSelected = following
    }

    private fun toggleFollow() {
        val current = channel ?: return
        val nowFollowing = KickFollowStore.toggle(requireContext(), current)
        bindFollowButton()
        Toast.makeText(
            requireContext(),
            getString(if (nowFollowing) R.string.kick_now_following else R.string.kick_unfollowed),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun openChat() {
        val current = channel ?: return
        findNavController().navigate(
            R.id.kickChatFragment,
            bundleOf(
                KEY_CHANNEL_ID to current.id,
                KEY_CHATROOM_ID to current.chatroomId,
                KEY_SLUG to current.slug,
            ),
        )
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val KEY_SLUG = "slug"
        const val KEY_CHANNEL_ID = "channelId"
        const val KEY_CHATROOM_ID = "chatroomId"
        const val KEY_CATEGORY_SLUG = "categorySlug"
        const val KEY_CATEGORY_NAME = "categoryName"
    }
}
