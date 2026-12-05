package com.orchestrator.app.nav

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.orchestrator.app.MainActivity
import kotlinx.serialization.Serializable

// Type-safe navigation routes (navigation-compose 2.8 + kotlinx.serialization).

@Serializable data object LoginRoute
@Serializable data object MainRoute
@Serializable data object SettingsRoute

/** Deep link `orchestrator://todo/{id}`. */
@Serializable data class TodoRoute(val id: String)

/** Deep link `orchestrator://event/{calendarId}/{eventId}`. */
@Serializable data class EventRoute(val calendarId: String, val eventId: String)

/** Deep link `orchestrator://suggestion/{id}`. */
@Serializable data class SuggestionRoute(val id: String)

// Bottom tabs (nested NavHost inside MainRoute).
@Serializable data object CalendarTab
@Serializable data object TodosTab

/** Builds deep-link URIs/intents, e.g. for notification PendingIntents. */
object DeepLinks {
    const val SCHEME = "orchestrator"
    const val TODO_BASE = "$SCHEME://todo"
    const val EVENT_BASE = "$SCHEME://event"
    const val SUGGESTION_BASE = "$SCHEME://suggestion"

    fun todo(id: String): Uri = Uri.parse("$TODO_BASE/${Uri.encode(id)}")
    fun event(calendarId: String, eventId: String): Uri =
        Uri.parse("$EVENT_BASE/${Uri.encode(calendarId)}/${Uri.encode(eventId)}")
    fun suggestion(id: String): Uri = Uri.parse("$SUGGESTION_BASE/${Uri.encode(id)}")

    /**
     * Explicit VIEW intent into [MainActivity] for [uri]. While the app runs, AppNavGraph pushes
     * the screen on the current stack (onNewIntent); on a cold start the NavHost handles it.
     */
    fun intent(context: Context, uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
