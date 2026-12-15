package com.nautymac.picostereo

import android.app.Activity
import android.app.Application
import android.app.appfunctions.AppFunctionException
import android.app.appfunctions.AppFunctionService
import android.app.appfunctions.ExecuteAppFunctionRequest
import android.app.appfunctions.ExecuteAppFunctionResponse
import android.app.appsearch.GenericDocument
import android.content.Context
import android.content.Intent
import android.content.pm.SigningInfo
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.util.Log

/**
 * What the headset's assistant can have the app do when the viewer asks for it by voice.
 *
 * The assistant finds an app's functions through Android's App Functions (Android 16): the app
 * lists them in two files in its assets and names a service that carries them out. The files come
 * from the app's assistant.json by way of tools/app_functions.py; the service is
 * [PicoAssistantService]; what each one does is [register]ed here when the process starts.
 *
 * The answer goes to the assistant, and so to its maker's servers. It says whether the thing was
 * done and no more: no file names, no names of computers.
 */
object PicoAssistant {
    /** Does one thing, on the main thread. Returns a short sentence for the assistant. */
    fun interface Action {
        @Throws(Refusal::class) fun run(args: Args): String
    }

    /** The thing cannot be done now; [message] says why, for the assistant to pass on. */
    class Refusal(message: String) : Exception(message)

    class Args internal constructor(private val document: GenericDocument) {
        /** Empty if the assistant left it out. */
        fun text(name: String): String = document.getPropertyString(name)?.trim().orEmpty()

        fun number(name: String): Double? =
            when (val value = document.getProperty(name)) {
                is LongArray -> value.firstOrNull()?.toDouble()
                is DoubleArray -> value.firstOrNull()
                is Array<*> -> (value.firstOrNull() as? String)?.toDoubleOrNull()
                else -> null
            }

        /** For Java: NaN if the assistant left it out. */
        fun numberOrNaN(name: String): Double = number(name) ?: Double.NaN

        fun flag(name: String, otherwise: Boolean): Boolean =
            (document.getProperty(name) as? BooleanArray)?.firstOrNull() ?: otherwise
    }

    private val actions = HashMap<String, Action>()

    /** [name] is the function's name in assistant.json. */
    @JvmStatic
    fun register(name: String, action: Action) {
        actions[name] = action
    }

    private var inSight = 0

    internal fun watch(app: Application) =
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    inSight++
                }

                override fun onActivityStopped(activity: Activity) {
                    inSight--
                }

                override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            })

    /**
     * Opens a screen of the app. Android lets an app do that only while it is in sight, and drops
     * the attempt without a word otherwise. The assistant can open the app itself, so it is told.
     */
    @JvmStatic
    @Throws(Refusal::class)
    fun open(context: Context, intent: Intent) {
        if (inSight <= 0) {
            throw Refusal("The app is not open. Open the app first, then ask for this again.")
        }
        // From an activity it joins that one's window; otherwise it would get one of its own.
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    internal fun find(id: String): Action? = actions[id.substringAfterLast('#')]
}

/** Bound by the system alone (see the permission in the manifest), for the assistant. */
class PicoAssistantService : AppFunctionService() {
    override fun onExecuteFunction(
        request: ExecuteAppFunctionRequest,
        callingPackage: String,
        callingPackageSigningInfo: SigningInfo,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>,
    ) {
        // The call comes in on a binder thread, and everything asked for touches the screen.
        PicoStereo.runOnMain {
            if (!cancellationSignal.isCanceled) carryOut(request, callingPackage, callback)
        }
    }

    private fun carryOut(
        request: ExecuteAppFunctionRequest,
        callingPackage: String,
        callback: OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>,
    ) {
        val id = request.functionIdentifier
        val action = PicoAssistant.find(id)
        if (action == null) {
            callback.onError(
                AppFunctionException(AppFunctionException.ERROR_FUNCTION_NOT_FOUND, "no function $id"))
            return
        }
        val answer =
            try {
                result(true, 0, action.run(PicoAssistant.Args(request.parameters)))
            } catch (e: PicoAssistant.Refusal) {
                result(false, 1, e.message.orEmpty())
            } catch (e: RuntimeException) {
                Log.w(PicoStereo.TAG, "assistant: $id", e)
                callback.onError(
                    AppFunctionException(AppFunctionException.ERROR_APP_UNKNOWN_ERROR, "it failed"))
                return
            }
        Log.i(PicoStereo.TAG, "assistant: ${id.substringAfterLast('#')} for $callingPackage")
        callback.onResult(answer)
    }

    /** The shape in which the headset's own apps answer their assistant. */
    private fun result(success: Boolean, code: Long, message: String): ExecuteAppFunctionResponse {
        val value =
            GenericDocument.Builder<GenericDocument.Builder<*>>("", "", RESULT_TYPE)
                .setPropertyBoolean("success", success)
                .setPropertyLong("code", code)
                .setPropertyString("message", message)
                .setPropertyString("extra", "")
                .build()
        return ExecuteAppFunctionResponse(
            GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                .setPropertyDocument(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE, value)
                .build())
    }

    private companion object {
        const val RESULT_TYPE = "com.pico.assistant.agentservice.appfunctions.model.AppFunctionResult"
    }
}
