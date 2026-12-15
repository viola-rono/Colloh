package com.telefam.developersforrum.backend.security

import com.telefam.developersforrum.backend.model.ChatWsServerFrame
import com.telefam.developersforrum.backend.model.RealtimeEventDto
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class TelefamRealtimeHub {
    private class UserBus {
        val subscribers = AtomicInteger(0)
        val flow = MutableSharedFlow<RealtimeEventDto>(
            replay = 0,
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }

    private class ChatBus {
        val subscribers = AtomicInteger(0)
        val flow = MutableSharedFlow<ChatWsServerFrame>(
            replay = 0,
            extraBufferCapacity = 128,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }

    private val buses = ConcurrentHashMap<UUID, UserBus>()
    private val chatBuses = ConcurrentHashMap<UUID, ChatBus>()

    fun subscribe(userId: UUID): Flow<RealtimeEventDto> {
        val bus = buses.computeIfAbsent(userId) { UserBus() }
        bus.subscribers.incrementAndGet()
        return bus.flow.onCompletion {
            if (bus.subscribers.decrementAndGet() <= 0) {
                buses.remove(userId, bus)
            }
        }
    }

    fun subscribeChat(userId: UUID): Flow<ChatWsServerFrame> {
        val bus = chatBuses.computeIfAbsent(userId) { ChatBus() }
        bus.subscribers.incrementAndGet()
        return bus.flow.onCompletion {
            if (bus.subscribers.decrementAndGet() <= 0) {
                chatBuses.remove(userId, bus)
            }
        }
    }

    fun isUserOnline(userId: UUID): Boolean = (chatBuses[userId]?.subscribers?.get() ?: 0) > 0

    fun publishToUser(userId: UUID, event: RealtimeEventDto) {
        buses[userId]?.flow?.tryEmit(event)
    }

    fun publishToUsers(userIds: Iterable<UUID>, event: RealtimeEventDto) {
        for (uid in userIds.distinct()) {
            buses[uid]?.flow?.tryEmit(event)
        }
    }

    fun publishChatFrame(userId: UUID, frame: ChatWsServerFrame) {
        chatBuses[userId]?.flow?.tryEmit(frame)
    }

    fun publishChatFrames(userIds: Iterable<UUID>, frame: ChatWsServerFrame) {
        for (uid in userIds.distinct()) {
            chatBuses[uid]?.flow?.tryEmit(frame)
        }
    }
}
