package app.syncfixes.extension.syncforreddit;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

/**
 * Sync plays YouTube links in its own player (CustomYouTubeVideoActivity), built on Google's retired YouTube
 * Android Player API. That library doesn't play anything itself: it hands playback to a service in the YouTube
 * app, which current YouTube apps no longer provide, so the player only shows "An error occurred while
 * initializing the YouTube player" or a YouTube playback error. Sync's own workaround is to untick
 * Settings > Link handling > YouTube videos, which makes it open YouTube links with a plain ACTION_VIEW. This does
 * the same for every YouTube link: Android opens it in the YouTube app, or in the browser without it.
 */
@SuppressWarnings("unused")
public final class OpenYouTubeInAppPatch {
    private OpenYouTubeInAppPatch() {
    }

    /** Replaces Sync's YouTube link handler (LinkHandler), which started the built-in player. Never throws. */
    public static void openVideoLink(Context context, String link) {
        try {
            String url = YouTubeLinks.appUrl(link);
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url != null ? url : link));
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(Responses.TAG, "No app can open the YouTube link");
            try {
                Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show();
            } catch (RuntimeException ignored) {
                // Nothing more to do: the link stays unopened, as when Sync has no app for it.
            }
        } catch (RuntimeException e) {
            Log.e(Responses.TAG, "Could not open the YouTube link", e);
        }
    }

    /**
     * Hooked into Sync's link router (LinkHelper) after its own YouTube check: whether a link that check rejected
     * is still a single YouTube video (Shorts, youtube-nocookie.com embeds, watch links containing "playlist"), so it
     * goes to the YouTube link handler instead of Sync's browser. Never throws.
     */
    public static boolean isVideoLink(String link) {
        return YouTubeLinks.isVideoLink(link);
    }
}
