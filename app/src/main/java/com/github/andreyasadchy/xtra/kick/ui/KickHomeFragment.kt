package com.github.andreyasadchy.xtra.kick.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickHomeBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickStream
import com.github.andreyasadchy.xtra.kick.player.KickPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async

/**
 * Kick home: live streams from api.kick.com/private/v1/livestreams
 * (viewer order, cursor pages of 20), same card pattern as the Twitch lists.
 * Tapping a card opens the broadcast in the existing Xtra player.
 */
class KickHomeFragment : Fragment() {

    private var _binding: FragmentKickHomeBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private val adapter = KickStreamAdapter(
        onClick = { stream -> openStream(stream) },
        onChatClick = { stream -> KickNav.openChat(this, api, stream.slug) },
    )
    private val followStripAdapter = KickFollowStripAdapter { item ->
        findNavController().navigate(
            R.id.kickChannelFragment,
            androidx.core.os.bundleOf(KickChannelFragment.KEY_SLUG to item.slug),
        )
    }
    private var stripJob: Job? = null
    private var nextCursor: String? = null
    private var loading = false
    private var loadJob: Job? = null
    private var initialFocusDone = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            kickList.layoutManager = GridLayoutManager(requireContext(), KickGrid.spanCount(requireContext()))
            kickList.adapter = adapter
            kickList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return
                    val manager = recyclerView.layoutManager as? GridLayoutManager ?: return
                    val nearEnd = manager.findLastVisibleItemPosition() >= manager.itemCount - 4
                    if (nearEnd) loadNextPage()
                }
            })
            kickSearchButton.setOnClickListener {
                findNavController().navigate(R.id.kickSearchFragment)
            }
            kickCategoriesButton.setOnClickListener {
                findNavController().navigate(R.id.kickCategoriesFragment)
            }
            kickFollowedButton.setOnClickListener {
                findNavController().navigate(R.id.kickFollowedFragment)
            }
            kickFollowedStrip.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
                requireContext(), androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false,
            )
            kickFollowedStrip.adapter = followStripAdapter
            kickRetryButton.setOnClickListener { refresh() }
            kickRefresh.setOnRefreshListener {
                refresh()
                loadFollowStrip()
            }
        }
        refresh()
        loadFollowStrip()
    }

    override fun onResume() {
        super.onResume()
        loadFollowStrip()
    }

    /** Followed Kick channels on top of the streams area (live first). */
    private fun loadFollowStrip() {
        val follows = com.github.andreyasadchy.xtra.kick.follow.KickFollowStore.all(requireContext())
        val bindingRef = _binding ?: return
        if (follows.isEmpty()) {
            bindingRef.kickFollowedSection.isVisible = false
            followStripAdapter.submitList(emptyList())
            return
        }
        bindingRef.kickFollowedSection.isVisible = true
        // Instant cached row first, then live state.
        followStripAdapter.submitList(follows.map { KickFollowUi(followed = it) })
        stripJob?.cancel()
        stripJob = viewLifecycleOwner.lifecycleScope.launch {
            val items = kotlinx.coroutines.coroutineScope {
                follows.map { followed ->
                    async {
                        val channel = try {
                            api.channel(followed.slug).also {
                                com.github.andreyasadchy.xtra.kick.follow.KickFollowStore.update(requireContext(), it)
                            }
                        } catch (e: Exception) {
                            null
                        }
                        KickFollowUi(followed = followed, channel = channel)
                    }
                }.awaitAll()
            }
            followStripAdapter.submitList(
                items.sortedWith(
                    compareByDescending<KickFollowUi> { it.isLive }
                        .thenBy { (it.channel?.username ?: it.followed.username).lowercase() },
                ),
            )
        }
    }

    private fun refresh() {
        nextCursor = null
        adapter.submitList(emptyList())
        binding.kickErrorBox.isVisible = false
        loadNextPage(initial = true)
    }

    private fun loadNextPage(initial: Boolean = false) {
        if (loading) return
        if (!initial && nextCursor == null && adapter.itemCount > 0) return
        loading = true
        binding.kickProgress.isVisible = adapter.itemCount == 0
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page = api.liveStreams(nextCursor)
                val merged = adapter.currentList + page.items
                adapter.submitList(merged)
                nextCursor = page.nextCursor
                binding.kickErrorBox.isVisible = false
                if (!initialFocusDone && merged.isNotEmpty() && KickUi.isTv(requireContext())) {
                    initialFocusDone = true
                    binding.kickList.post {
                        binding.kickList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                            ?: binding.kickSearchButton.requestFocus()
                    }
                }
            } catch (e: Exception) {
                if (adapter.itemCount == 0) {
                    binding.kickErrorText.text = e.message ?: getString(R.string.kick_loading_error)
                    binding.kickErrorBox.isVisible = true
                } else {
                    Toast.makeText(requireContext(), e.message ?: getString(R.string.kick_loading_error), Toast.LENGTH_SHORT).show()
                }
            } finally {
                loading = false
                binding.kickProgress.isVisible = false
                binding.kickRefresh.isRefreshing = false
            }
        }
    }

    private fun openStream(stream: KickStream) {
        val context = requireContext()
        Toast.makeText(context, R.string.kick_opening_stream, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            when (val result = KickPlayer.play(context, stream)) {
                is KickPlayer.Result.Failed ->
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                KickPlayer.Result.Started -> Unit
            }
        }
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        stripJob?.cancel()
        _binding = null
        super.onDestroyView()
    }
}
