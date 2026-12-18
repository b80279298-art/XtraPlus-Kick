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
import androidx.recyclerview.widget.LinearLayoutManager
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickFollowedBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.follow.KickFollowStore
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.player.KickPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/**
 * Kick's own "following" screen (the Twitch FollowPager is a protected
 * Twitch surface and stays untouched). Followed channels listed with live
 * state first; live ones can be watched directly in the existing player.
 */
class KickFollowedFragment : Fragment() {

    private var _binding: FragmentKickFollowedBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private val adapter = KickFollowedAdapter(
        onOpen = { item ->
            findNavController().navigate(
                R.id.kickChannelFragment,
                bundleOf(KickChannelFragment.KEY_SLUG to item.slug),
            )
        },
        onWatch = { channel -> watch(channel) },
        onUnfollow = { followed ->
            KickFollowStore.remove(requireContext(), followed.slug)
            Toast.makeText(requireContext(), R.string.kick_unfollowed, Toast.LENGTH_SHORT).show()
            load()
        },
    )
    private var loadJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickFollowedBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            kickList.layoutManager = LinearLayoutManager(requireContext())
            kickList.adapter = adapter
            kickRefresh.setOnRefreshListener { load() }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val follows = KickFollowStore.all(requireContext())
        binding.kickEmptyText.isVisible = follows.isEmpty()
        if (follows.isEmpty()) {
            adapter.submitList(emptyList())
            binding.kickProgress.isVisible = false
            binding.kickErrorText.isVisible = false
            return
        }
        binding.kickProgress.isVisible = true
        binding.kickErrorText.isVisible = false
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val items = follows.map { followed ->
                    async {
                        val channel = try {
                            api.channel(followed.slug).also { KickFollowStore.update(requireContext(), it) }
                        } catch (e: Exception) {
                            null
                        }
                        KickFollowUi(followed = followed, channel = channel)
                    }
                }.awaitAll()
                // Live first (the streams area), then offline, by name.
                adapter.submitList(
                    items.sortedWith(
                        compareByDescending<KickFollowUi> { it.isLive }
                            .thenBy { (it.channel?.username ?: it.followed.username).lowercase() },
                    ),
                )
                binding.kickEmptyText.isVisible = false
            } catch (e: Exception) {
                binding.kickErrorText.text = e.message ?: getString(R.string.kick_loading_error)
                binding.kickErrorText.isVisible = true
            } finally {
                binding.kickProgress.isVisible = false
                binding.kickRefresh.isRefreshing = false
            }
        }
    }

    private fun watch(channel: KickChannel) {
        val context = requireContext()
        Toast.makeText(context, R.string.kick_opening_stream, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val fresh = try {
                api.channel(channel.slug)
            } catch (e: Exception) {
                channel
            }
            when (val result = KickPlayer.play(context, fresh)) {
                is KickPlayer.Result.Failed -> Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                KickPlayer.Result.Started -> Unit
            }
        }
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        _binding = null
        super.onDestroyView()
    }
}
