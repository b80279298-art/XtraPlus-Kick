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
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickCategoryBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickStream
import com.github.andreyasadchy.xtra.kick.player.KickPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Live streams of one Kick category. The listing endpoint has no category
 * filter, so [KickApi.liveStreamsInCategory] walks viewer-ordered pages and
 * filters by slug (bounded) — see docs/KICK_INTEGRATION.md.
 */
class KickCategoryFragment : Fragment() {

    private var _binding: FragmentKickCategoryBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private val adapter = KickStreamAdapter(
        onClick = { stream -> openStream(stream) },
        onChatClick = { stream -> KickNav.openChat(this, api, stream.slug) },
    )
    private var loadJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickCategoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val slug = arguments?.getString(KickChannelFragment.KEY_CATEGORY_SLUG).orEmpty()
        val name = arguments?.getString(KickChannelFragment.KEY_CATEGORY_NAME)?.takeIf { it.isNotBlank() } ?: slug
        with(binding) {
            kickToolbar.title = name
            kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            kickList.layoutManager = GridLayoutManager(requireContext(), KickGrid.spanCount(requireContext()))
            kickList.adapter = adapter
            kickRefresh.setOnRefreshListener { load(slug) }
        }
        load(slug)
    }

    private fun load(slug: String) {
        binding.kickProgress.isVisible = true
        binding.kickErrorText.isVisible = false
        binding.kickEmptyText.isVisible = false
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val streams = api.liveStreamsInCategory(slug)
                adapter.submitList(streams)
                binding.kickEmptyText.isVisible = streams.isEmpty()
                if (streams.isNotEmpty() && KickUi.isTv(requireContext())) {
                    binding.kickList.post {
                        binding.kickList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    }
                }
            } catch (e: Exception) {
                binding.kickErrorText.text = e.message ?: getString(R.string.kick_loading_error)
                binding.kickErrorText.isVisible = true
            } finally {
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
