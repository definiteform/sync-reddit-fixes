/*
 * Based on TheLastWallaby/revanced-redditsync's "Sync: open YouTube in the YouTube app" (issue #60), GPLv3,
 * rewritten to match by source file names so it works on Sync and Sync Pro.
 */
package app.syncfixes.patches.syncforreddit.fix.youtube

import app.revanced.patcher.extensions.ExternalLabel
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.extensions.addInstructionsWithLabels
import app.revanced.patcher.extensions.instructions
import app.revanced.patcher.extensions.methodReference
import app.revanced.patcher.extensions.string
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.syncfixes.patches.syncforreddit.shared.Constants.COMPATIBILITY_SYNC_ALL
import app.syncfixes.patches.syncforreddit.shared.Constants.EXTENSION
import app.syncfixes.patches.syncforreddit.shared.requireExtensionClass
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.BuilderSwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

@Suppress("unused")
val openYouTubeInAppPatch = bytecodePatch(
    name = "Open YouTube in the YouTube app",
    description = "Opens YouTube videos, Shorts and live links in the YouTube app (or the browser without it) " +
        "instead of Sync's built-in player, which fails (\"An error occurred\") because it relies on Google's " +
        "retired YouTube Android Player API. Works on Sync and Sync Pro.",
) {
    compatibleWith(*COMPATIBILITY_SYNC_ALL)

    extendWith(EXTENSION)

    apply {
        requireExtensionClass(EXTENSION_CLASS)

        val handler = youTubeLinkHandlerMethod
        val router = linkRouterMethod

        // Check both methods before changing either.

        // The handler's link is its third parameter (p2), the one it gives the player as the "url" extra.
        // All four parameters take one register each.
        val linkParameter = handler.implementation!!.registerCount - 4 + 2
        val handlerPassesLink = handler.instructions.any { instruction ->
            instruction.methodReference?.let {
                it.definingClass == "Landroid/content/Intent;" && it.name == "putExtra" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf(STRING, STRING)
            } == true && instruction.registers().getOrNull(2) == linkParameter
        }
        if (!handlerPassesLink) {
            throw PatchException("Unexpected YouTube link handler $handler: the link is not its third parameter")
        }

        // In the router, Sync's YouTube check is followed by its result, a branch on it, and the "Was YouTube" log:
        //     invoke-static {link}, LinkTypeHelper->isYouTube(String)Z
        //     move-result result
        //     if-eqz result, :not_youtube
        //     const-string ..., "Was YouTube"
        // and the same link then goes to the handler.
        fun unexpectedRouter(): Nothing = throw PatchException("Unexpected YouTube check in the link router $router")
        val code = router.instructions
        val log = code.indices.singleOrNull { code[it].string == "Was YouTube" } ?: unexpectedRouter()
        val check = log - 3
        val call = code.getOrNull(check) ?: unexpectedRouter()
        val link = call.registers().singleOrNull() ?: unexpectedRouter()
        val moveResult = code[check + 1]
        val result = (moveResult as? OneRegisterInstruction)?.registerA ?: unexpectedRouter()
        val branch = code[check + 2]
        val handoff = code.drop(log).firstOrNull { it.methodReference?.isSameAs(handler) == true }
        val branchTargets = code.branchTargets()

        val routerLayoutMatches =
            (call.opcode == Opcode.INVOKE_STATIC || call.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                call.methodReference?.let {
                    it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf(STRING)
                } == true &&
                moveResult.opcode == Opcode.MOVE_RESULT && result != link &&
                branch.opcode == Opcode.IF_EQZ && (branch as OneRegisterInstruction).registerA == result &&
                // Code added before the branch only runs if nothing jumps to the result or the branch directly.
                moveResult !in branchTargets && branch !in branchTargets &&
                handoff?.registers()?.getOrNull(2) == link
        if (!routerLayoutMatches) unexpectedRouter()

        // Open every link that reaches the handler with ACTION_VIEW instead of starting the built-in player.
        handler.addInstructions(
            0,
            """
                invoke-static { p0, p2 }, $EXTENSION_CLASS->openVideoLink($CONTEXT$STRING)V
                return-void
            """,
        )

        // Also send single YouTube videos the check rejects (Shorts, embeds) to the handler, not Sync's browser.
        router.addInstructionsWithLabels(
            check + 2,
            """
                if-nez v$result, :youtube
                invoke-static/range { v$link .. v$link }, $EXTENSION_CLASS->isVideoLink($STRING)Z
                move-result v$result
            """,
            ExternalLabel("youtube", branch),
        )
    }
}

/** The registers an invoke instruction passes, in order. */
private fun Instruction.registers(): List<Int> = when (this) {
    is FiveRegisterInstruction ->
        listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
    else -> emptyList()
}

private fun MethodReference.isSameAs(method: MethodReference) =
    definingClass == method.definingClass && name == method.name && returnType == method.returnType &&
        parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)

/** The instructions that branches and switches jump to. Try block boundaries don't count. */
private fun List<BuilderInstruction>.branchTargets(): Set<Instruction> = flatMap { instruction ->
    when (instruction) {
        is BuilderOffsetInstruction -> listOf(instruction.target)
        is BuilderSwitchPayload -> instruction.switchElements.map { it.target }
        else -> emptyList()
    }
}.mapNotNull { it.location.instruction }.toSet()
