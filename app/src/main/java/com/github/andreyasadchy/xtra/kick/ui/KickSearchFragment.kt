package com.github.andreyasadchy.xtra.kick.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickSearchBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Kick channel search. Kick exposes no public channel-search JSON endpoint
 * (probed 2026-12-17 — see docs/KICK_INTEGRATION.md), so search is:
 *  1. an exact slug lookup (GET /api/v2/channels/{slug}) — opens offline
 *     channels too, with their real state;
 *  2. a match over the live catalogue pages (username / title / category).
 * Tapping a result opens the channel page.
 */
class KickSearchFragment : Fragment() {

    private var _binding: FragmentKickSearchBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private val adapter = KickStreamAdapter(
        onClick = { stream -> openChannel(stream.slug) },
        onChatClick = { stream -> KickNav.openChat(this, api, stream.slug) },
    )
    private var searchJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            kickList.layoutManager = GridLayoutManager(requireContext(), KickGrid.spanCount(requireContext()))
            kickList.adapter = adapter
            kickSearchSubmit.setOnClickListener { search() }
            kickQueryInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    search()
                    true
                } else {
                    false
                }
            }
            if (KickUi.isTv(requireContext())) kickQueryInput.requestFocus()
        }
    }

    private fun search() {
        val query = binding.kickQueryInput.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return
        binding.kickProgress.isVisible = true
        binding.kickEmptyText.isVisible = false
        binding.kickHintText.isVisible = false
        searchJob?.cancel()
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val results = mutableListOf<KickStream>()
                val seen = mutableSetOf<String>()

                // 1) exact slug lookup (query as typed, lowercased, spaces removed)
                val slugCandidate = query.lowercase().replace(" ", "").removePrefix("@")
                try {
                    val channel = api.channel(slugCandidate)
                    results += KickStream(
                        slug = channel.slug,
                        username = channel.username,
                        avatarUrl = channel.avatarUrl,
                        title = channel.title,
                        categoryName = channel.categoryName,
                        categorySlug = channel.categorySlug,
                        categoryImageUrl = channel.categoryImageUrl,
                        viewers = channel.viewers,
                        thumbnailUrl = channel.thumbnailUrl,
                        startedAt = channel.startedAt,
                        isLive = channel.isLive,
                    )
                    seen += channel.slug.lowercase()
                } catch (e: KickApi.ChannelNotFound) {
                    // not an exact channel — catalogue match below still runs
                }

                // 2) match over live catalogue pages (bounded walk)
                val needle = query.lowercase()
                var cursor: String? = null
                var pages = 0
                while (pages < 5) {
                    val page = api.liveStreams(cursor)
                    if (page.items.isEmpty()) break
                    page.items.filter { stream ->
                        stream.slug.lowercase() !in seen &&
                            (stream.username.lowercase().contains(needle) ||
                                stream.slug.lowercase().contains(needle) ||
                                stream.title?.lowercase()?.contains(needle) == true ||
                                stream.categoryName?.lowercase()?.contains(needle) == true)
                    }.forEach { stream ->
                        results += stream
                        seen += stream.slug.lowercase()
                    }
                    cursor = page.nextCursor ?: break
                    pages++
                }

                adapter.submitList(results)
                binding.kickEmptyText.isVisible = results.isEmpty()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), e.message ?: getString(R.string.kick_loading_error), Toast.LENGTH_SHORT).show()
                binding.kickEmptyText.isVisible = adapter.itemCount == 0
            } finally {
                binding.kickProgress.isVisible = false
            }
        }
    }

    private fun openChannel(slug: String) {
        findNavController().navigate(
            R.id.kickChannelFragment,
            bundleOf(KickChannelFragment.KEY_SLUG to slug),
        )
    }

    override fun onDestroyView() {
        searchJob?.cancel()
        _binding = null
        super.onDestroyView()
    }
}
