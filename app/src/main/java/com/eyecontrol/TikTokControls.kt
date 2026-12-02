package com.eyecontrol

object TikTokControls {
    enum class Mode { REGULAR, SWIPES, BLOCKED }

    val packages = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    fun mode(packageName: String, fullPortraitWindow: Boolean, blocked: Boolean, feedVisible: Boolean): Mode =
        when {
            packageName !in packages -> Mode.REGULAR
            blocked || !fullPortraitWindow -> Mode.BLOCKED
            feedVisible -> Mode.SWIPES
            else -> Mode.REGULAR
        }

    /** TikTok also hosts profile grids, search and conversations in the same portrait activity. */
    class FeedEvidence {
        private var player = false
        private var like = false
        private var secondaryAction = false

        fun observe(className: String, id: String, label: String, coversVideo: Boolean, onRail: Boolean,
                    pagesVertically: Boolean) {
            val name = id.substringAfterLast('/').lowercase()
            if (coversVideo && (pagesVertically || className.endsWith("SurfaceView") ||
                    className.endsWith("TextureView") || name.contains("feed_viewpager") ||
                    name.contains("video_player"))) player = true
            if (!onRail) return
            val words = label.lowercase()
            if (name.contains("digg") || words.contains("like") || words.contains("нравится")) like = true
            if (name.contains("comment") || name.contains("share") || words.contains("comment") ||
                words.contains("share") || words.contains("коммент") || words.contains("поделиться")) secondaryAction = true
        }

        val detected get() = player || (like && secondaryAction)
    }

    fun isPanel(description: String, id: String): Boolean {
        val resourceName = id.substringAfterLast('/').lowercase()
        return resourceName.contains("comment_panel") || resourceName.contains("comment_sheet") ||
            resourceName.contains("bottom_sheet") || description.equals("Comments", ignoreCase = true) ||
            description.equals("Комментарии", ignoreCase = true)
    }
}
