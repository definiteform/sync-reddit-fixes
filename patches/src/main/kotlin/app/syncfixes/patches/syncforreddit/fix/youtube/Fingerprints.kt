package app.syncfixes.patches.syncforreddit.fix.youtube

import app.revanced.patcher.extensions.instructionsOrNull
import app.revanced.patcher.extensions.type
import app.revanced.patcher.patch.BytecodePatchContext
import app.syncfixes.patches.syncforreddit.shared.Constants.EXTENSION_PACKAGE
import app.syncfixes.patches.syncforreddit.shared.hasStrings
import app.syncfixes.patches.syncforreddit.shared.isStatic
import app.syncfixes.patches.syncforreddit.shared.methodInSourceFile
import com.android.tools.smali.dexlib2.Opcode

/**
 * Sync keeps its source file names, so classes are matched by them. Obfuscated names differ between
 * Sync and Sync Pro (LinkHandler is y7/a and j7/a).
 */
internal const val EXTENSION_CLASS = "$EXTENSION_PACKAGE/OpenYouTubeInAppPatch;"

/** Sync's built-in YouTube player. It is an activity, so its name is not obfuscated. */
private const val YOUTUBE_PLAYER = "Lcom/laurencedawson/reddit_sync/ui/activities/CustomYouTubeVideoActivity;"

internal const val CONTEXT = "Landroid/content/Context;"
internal const val STRING = "Ljava/lang/String;"

/**
 * LinkHandler's YouTube link handler, static (Context, shared-element pairs, link, String)V: it starts
 * CustomYouTubeVideoActivity with the link when Sync's "YouTube videos" link setting is on, and otherwise opens
 * the link with ACTION_VIEW.
 */
internal val BytecodePatchContext.youTubeLinkHandlerMethod
    get() = methodInSourceFile("LinkHandler.java", "the YouTube link handler") {
        isStatic && returnType == "V" &&
            parameterTypes.map(CharSequence::toString).let {
                it.size == 4 && it[0] == CONTEXT && it[1].startsWith("[") && it[2] == STRING && it[3] == STRING
            } &&
            hasStrings("Opening video link: ") &&
            instructionsOrNull?.any { it.opcode == Opcode.CONST_CLASS && it.type == YOUTUBE_PLAYER } == true
    }

/** LinkHelper's link router, which sends the links its YouTube check accepts to [youTubeLinkHandlerMethod]. */
internal val BytecodePatchContext.linkRouterMethod
    get() = methodInSourceFile("LinkHelper.java", "the link router") {
        isStatic && returnType == "Z" && parameterTypes.firstOrNull()?.toString() == CONTEXT &&
            hasStrings("Was YouTube")
    }
