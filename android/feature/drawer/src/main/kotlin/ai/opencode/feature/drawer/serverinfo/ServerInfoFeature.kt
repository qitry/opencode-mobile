package ai.opencode.feature.drawer.serverinfo

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.Effect
import ai.opencode.core.store.Reduced
import ai.opencode.core.store.Reducer
import ai.opencode.core.store.cancellable
import ai.opencode.core.store.map
import ai.opencode.feature.settings.connection.ConnectionProbeClient
import ai.opencode.feature.settings.serverdetails.ServerDetailsFeature
import ai.opencode.server.OpenCodeServer
import kotlinx.coroutines.CancellationException

/**
 * Server Info: the current server's connection details and version, plus the server's MCP
 * servers, accounts and skills through [ServerDetailsFeature].
 */
class ServerInfoFeature : Reducer<ServerInfoFeature.State, ServerInfoFeature.Action> {
    data class State(
        val server: OpenCodeServer,
        val version: String? = null,
        val details: ServerDetailsFeature.State = ServerDetailsFeature.State(server = server),
    )

    sealed interface Action {
        data class Details(val action: ServerDetailsFeature.Action) : Action
        data object Task : Action
        data object RefreshTapped : Action
        data object Disappeared : Action
        data class VersionLoaded(val version: String?) : Action
    }

    private object CancelID {
        data object Version
    }

    private val detailsFeature = ServerDetailsFeature()

    override fun reduce(state: State, action: Action): Reduced<State, Action> = when (action) {
        Action.Task -> {
            val details = detailsFeature.reduce(state.details, ServerDetailsFeature.Action.Task)
            Reduced(
                state.copy(details = details.state),
                Effect.merge(details.effect.map { Action.Details(it) }, loadVersion(state)),
            )
        }
        Action.RefreshTapped -> {
            val details = detailsFeature.reduce(state.details, ServerDetailsFeature.Action.RefreshPulled)
            Reduced(
                state.copy(details = details.state),
                Effect.merge(details.effect.map { Action.Details(it) }, loadVersion(state)),
            )
        }
        Action.Disappeared -> {
            val details = detailsFeature.reduce(state.details, ServerDetailsFeature.Action.Disappeared)
            Reduced(
                state.copy(details = details.state),
                Effect.merge(details.effect.map { Action.Details(it) }, Effect.cancel(CancelID.Version)),
            )
        }
        is Action.VersionLoaded -> Reduced(state.copy(version = action.version))
        is Action.Details -> {
            val details = detailsFeature.reduce(state.details, action.action)
            Reduced(state.copy(details = details.state), details.effect.map { Action.Details(it) })
        }
    }

    private fun loadVersion(state: State): Effect<Action> {
        val server = state.server
        return Effect.run<Action> { send ->
            val version = try {
                dependency(ConnectionProbeClient).check(server).version
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            send(Action.VersionLoaded(version))
        }.cancellable(CancelID.Version, cancelInFlight = true)
    }
}
