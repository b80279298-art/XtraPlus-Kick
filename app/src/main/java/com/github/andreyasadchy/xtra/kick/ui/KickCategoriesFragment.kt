package com.github.andreyasadchy.xtra.kick.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickCategoriesBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickCategory
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Kick categories from api.kick.com/private/v1/categories (image, viewers,
 * directory), cursor-paged. The endpoint has no server-side name filter
 * (probed), so the search field filters the pages already loaded, and
 * loading extra pages on demand while a query is active.
 */
class KickCategoriesFragment : Fragment() {

    private var _binding: FragmentKickCategoriesBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private var all: List<KickCategory> = emptyList()
    private val adapter = KickCategoryAdapter { category -> openCategory(category) }
    private var nextCursor: String? = null
    private var reachedEnd = false
    private var loading = false
    private var loadJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickCategoriesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            kickList.layoutManager = GridLayoutManager(requireContext(), KickGrid.spanCount(requireContext()))
            kickList.adapter = adapter
            kickList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return
                    val manager = recyclerView.layoutManager as? GridLayoutManager ?: return
                    if (manager.findLastVisibleItemPosition() >= manager.itemCount - 4) loadNextPage()
                }
            })
            kickSearchInput.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    applyFilter()
                    // While searching, keep pulling pages so more matches can appear.
                    if (!s.isNullOrBlank() && !reachedEnd && !loading) loadNextPage()
                }

                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
            kickRetryButton.setOnClickListener { refresh() }
            kickRefresh.setOnRefreshListener { refresh() }
        }
        refresh()
    }

    private fun refresh() {
        all = emptyList()
        nextCursor = null
        reachedEnd = false
        adapter.submitList(emptyList())
        binding.kickErrorBox.isVisible = false
        loadNextPage()
    }

    private fun applyFilter() {
        val query = binding.kickSearchInput.text?.toString()?.trim()?.lowercase().orEmpty()
        val filtered = if (query.isEmpty()) {
            all
        } else {
            all.filter {
                it.name.lowercase().contains(query) ||
                    it.slug.lowercase().contains(query) ||
                    it.directoryName?.lowercase()?.contains(query) == true
            }
        }
        adapter.submitList(filtered)
    }

    private fun loadNextPage() {
        if (loading || reachedEnd) return
        loading = true
        binding.kickProgress.isVisible = all.isEmpty()
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                var page = api.categories(nextCursor)
                all = all + page.items
                nextCursor = page.nextCursor
                reachedEnd = page.nextCursor.isNullOrBlank()
                binding.kickErrorBox.isVisible = false
                applyFilter()
                // While a query is active, keep pulling pages so more matches can appear.
                while (!reachedEnd && !binding.kickSearchInput.text.isNullOrBlank()) {
                    page = api.categories(nextCursor)
                    all = all + page.items
                    nextCursor = page.nextCursor
                    reachedEnd = page.nextCursor.isNullOrBlank()
                    applyFilter()
                }
            } catch (e: Exception) {
                if (all.isEmpty()) {
                    binding.kickErrorText.text = e.message ?: getString(R.string.kick_loading_error)
                    binding.kickErrorBox.isVisible = true
                }
            } finally {
                loading = false
                binding.kickProgress.isVisible = false
                binding.kickRefresh.isRefreshing = false
            }
        }
    }

    private fun openCategory(category: KickCategory) {
        findNavController().navigate(
            R.id.kickCategoryFragment,
            bundleOf(
                KickChannelFragment.KEY_CATEGORY_SLUG to category.slug,
                KickChannelFragment.KEY_CATEGORY_NAME to category.name,
            ),
        )
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        _binding = null
        super.onDestroyView()
    }
}
