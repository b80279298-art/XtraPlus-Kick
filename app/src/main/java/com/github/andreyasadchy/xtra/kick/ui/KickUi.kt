package com.github.andreyasadchy.xtra.kick.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.DynamicDrawableSpan
import android.widget.ImageView
import android.widget.TextView
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.target
import coil3.request.transformations
import coil3.transform.CircleCropTransformation
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.github.andreyasadchy.xtra.kick.api.KickApi

/** Small Kick UI helpers shared by the Kick screens (existing Coil loader, same as the rest of the app). */
object KickUi {

    fun loadImage(view: ImageView, url: String?) {
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            return
        }
        val request = ImageRequest.Builder(view.context).apply {
            data(url)
            target(view)
        }.build()
        view.context.imageLoader.enqueue(request)
    }

    fun loadCircleImage(view: ImageView, url: String?) {
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            return
        }
        val request = ImageRequest.Builder(view.context).apply {
            data(url)
            transformations(CircleCropTransformation())
            target(view)
        }.build()
        view.context.imageLoader.enqueue(request)
    }

    fun formatViewers(viewers: Number): String {
        val v = viewers.toLong()
        return when {
            v < 1_000 -> v.toString()
            v < 1_000_000 -> String.format(Locale.US, "%.1fk", v / 1_000.0).removeSuffix(".0")
            else -> String.format(Locale.US, "%.1fM", v / 1_000_000.0).removeSuffix(".0")
        }
    }

    fun isTv(context: Context): Boolean =
        context.resources.getBoolean(com.github.andreyasadchy.xtra.R.bool.isTv)
}

/** A span whose drawable can be swapped in once the emote image arrives. */
class MutableImageSpan(var currentDrawable: Drawable) : DynamicDrawableSpan() {
    override fun getDrawable(): Drawable = currentDrawable
}

/**
 * Renders Kick chat content: `[emote:<id>:<name>]` tokens become inline
 * 22dp emote images (https://files.kick.com/emotes/<id>/fullsize), loaded
 * asynchronously with a transparent placeholder until they arrive.
 */
object KickEmoteText {

    private val cache = mutableMapOf<String, Drawable>()

    fun render(context: Context, content: String, target: TextView) {
        val builder = SpannableStringBuilder()
        val sizePx = (22 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val pending = mutableListOf<Pair<MutableImageSpan, String>>()

        var last = 0
        for (match in KickChatMessage.EMOTE_REGEX.findAll(content)) {
            builder.append(content, last, match.range.first)
            val emoteId = match.groupValues[1]
            val start = builder.length
            builder.append('\uFFFC')
            val placeholder = transparentPlaceholder(sizePx)
            val span = MutableImageSpan(placeholder)
            builder.setSpan(span, start, start + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            val cached = synchronized(cache) { cache[emoteId] }
            if (cached != null) {
                cached.setBounds(0, 0, sizePx, sizePx)
                span.currentDrawable = cached
            } else {
                pending += span to emoteId
            }
            last = match.range.last + 1
        }
        builder.append(content, last, content.length)
        target.text = builder
        if (pending.isEmpty()) return

        val viewRef = java.lang.ref.WeakReference(target)
        for ((span, emoteId) in pending) {
            Glide.with(context).load("https://files.kick.com/emotes/$emoteId/fullsize")
                .into(object : CustomTarget<Drawable>(sizePx, sizePx) {
                    override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                        resource.setBounds(0, 0, sizePx, sizePx)
                        synchronized(cache) { cache[emoteId] = resource }
                        span.currentDrawable = resource
                        val view = viewRef.get() ?: return
                        if (view.text === builder) {
                            // force relayout with the real emote drawable
                            view.text = builder
                        }
                    }

                    override fun onLoadCleared(placeholder: Drawable?) = Unit
                })
        }
    }

    fun clearCache() = synchronized(cache) { cache.clear() }
}

private fun transparentPlaceholder(sizePx: Int): Drawable =
    android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT).apply {
        setBounds(0, 0, sizePx, sizePx)
    }

/** Shared Kick navigation helpers. */
object KickNav {

    /** Resolves the channel (numeric ids) and opens its independent Kick chat. */
    fun openChat(fragment: androidx.fragment.app.Fragment, api: KickApi, slug: String) {
        val context = fragment.requireContext()
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            try {
                val channel = api.channel(slug)
                fragment.findNavController().navigate(
                    com.github.andreyasadchy.xtra.R.id.kickChatFragment,
                    androidx.core.os.bundleOf(
                        KickChannelFragment.KEY_CHANNEL_ID to channel.id,
                        KickChannelFragment.KEY_CHATROOM_ID to channel.chatroomId,
                        KickChannelFragment.KEY_SLUG to channel.slug,
                    ),
                )
            } catch (e: Exception) {
                android.widget.Toast.makeText(
                    context,
                    e.message ?: context.getString(com.github.andreyasadchy.xtra.R.string.kick_loading_error),
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
}
