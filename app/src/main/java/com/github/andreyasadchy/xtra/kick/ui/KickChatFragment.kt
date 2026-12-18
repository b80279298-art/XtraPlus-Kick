package com.github.andreyasadchy.xtra.kick.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentKickChatBinding
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.auth.KickChatSender
import com.github.andreyasadchy.xtra.kick.auth.KickSessionStore
import com.github.andreyasadchy.xtra.kick.chat.KickChatClient
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Independent Kick chat: recent history (website API) + live Centrifugo
 * guest feed, with automatic reconnect. Sending needs the viewer's own
 * Kick web session (saved on-device only) — reading never does.
 */
class KickChatFragment : Fragment() {

    private var _binding: FragmentKickChatBinding? = null
    private val binding get() = _binding!!

    private val api = KickApi()
    private val adapter = KickChatAdapter()
    private var chatClient: KickChatClient? = null
    private var historyJob: Job? = null
    private var channelId: Int = 0
    private var chatroomId: Int = 0
    private var historyLoaded = false
    private var historyErrorShown = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentKickChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        channelId = arguments?.getInt(KickChannelFragment.KEY_CHANNEL_ID) ?: 0
        chatroomId = arguments?.getInt(KickChannelFragment.KEY_CHATROOM_ID) ?: channelId
        val slug = arguments?.getString(KickChannelFragment.KEY_SLUG).orEmpty()

        with(binding) {
            kickToolbar.title = slug.ifBlank { getString(R.string.kick_open_chat) }
            kickToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            kickMessages.layoutManager = LinearLayoutManager(requireContext()).apply {
                stackFromEnd = true
            }
            kickMessages.adapter = adapter
            kickStatus.text = getString(R.string.kick_chat_connecting)
            kickSendButton.setOnClickListener { send() }
            kickInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    send()
                    true
                } else {
                    false
                }
            }
            kickSessionHint.setOnClickListener { showSessionDialog() }
            updateSessionHint()
        }
        loadHistory()
        connectLive()
    }

    private fun updateSessionHint() {
        binding.kickSessionHint.isVisible = !KickSessionStore.hasSession(requireContext())
    }

    private fun loadHistory() {
        if (channelId == 0) return
        historyJob?.cancel()
        historyJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val history = api.chatHistory(channelId)
                val known = adapter.currentList.map { it.id }.toSet()
                val merged = (history + adapter.currentList).distinctBy { it.id }
                    .filter { it.id !in known || it in history }
                // History is older than anything already shown live.
                val combined = (history.filter { h -> adapter.currentList.none { it.id == h.id } } +
                    adapter.currentList).distinctBy { it.id }
                adapter.submitList(combined)
                historyLoaded = true
                scrollToEnd()
            } catch (e: Exception) {
                // Live feed may still work; show it instead of a silent empty chat.
                if (!historyErrorShown) {
                    historyErrorShown = true
                    adapter.submitList(
                        adapter.currentList + KickChatMessage.system(getString(R.string.kick_chat_history_unavailable)),
                    )
                }
            } finally {
                binding.kickProgress.isVisible = false
            }
        }
    }

    private fun connectLive() {
        if (channelId == 0) return
        val client = KickChatClient(
            onMessage = { message ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                    if (adapter.currentList.any { it.id == message.id }) return@launch
                    adapter.submitList(adapter.currentList + message)
                    scrollToEnd()
                }
            },
            onState = { state ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                    if (state == KickChatClient.State.Connected && !historyLoaded) loadHistory()
                    binding.kickStatus.text = when (state) {
                        KickChatClient.State.Connecting -> getString(R.string.kick_chat_connecting)
                        KickChatClient.State.Connected -> getString(R.string.kick_chat_live)
                        KickChatClient.State.Reconnecting -> getString(R.string.kick_chat_reconnecting)
                        KickChatClient.State.Closed -> getString(R.string.kick_chat_reconnecting)
                    }
                }
            },
        )
        chatClient = client
        client.connect(channelId, chatroomId)
    }

    private fun scrollToEnd() {
        val count = adapter.itemCount
        if (count > 0) binding.kickMessages.scrollToPosition(count - 1)
    }

    private fun send() {
        val text = binding.kickInput.text?.trim().toString()
        if (text.isEmpty()) return
        if (!KickSessionStore.hasSession(requireContext())) {
            showSessionDialog()
            return
        }
        binding.kickSendButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val result = KickChatSender.send(requireContext(), chatroomId, text)
            withContext(Dispatchers.Main) {
                binding.kickSendButton.isEnabled = true
                when (result) {
                    KickChatSender.SendResult.Sent -> binding.kickInput.setText("")
                    is KickChatSender.SendResult.Failed ->
                        Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSessionDialog() {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = "session_token"
            setSingleLine(true)
            setText(KickSessionStore.get(context).orEmpty())
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.kick_session_dialog_title)
            .setMessage(R.string.kick_session_dialog_hint)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                KickSessionStore.set(context, input.text?.trim()?.toString())
                updateSessionHint()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        historyJob?.cancel()
        chatClient?.shutdown()
        chatClient = null
        _binding = null
        super.onDestroyView()
    }
}
