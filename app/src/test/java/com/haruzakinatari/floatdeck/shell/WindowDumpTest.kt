package com.haruzakinatari.floatdeck.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowDumpTest {

    // Trimmed from `dumpsys window windows` on Android 14: Settings in a floating window on display 2.
    private val dump = """
        WINDOW MANAGER WINDOWS (dumpsys window windows)
          Window #0 Window{9dc7a56 u0 com.android.settings/com.android.settings.Settings}:
            mDisplayId=2 rootTaskId=11 mSession=Session{d2d9066 1040:1000} mClient=android.os.BinderProxy@e6dc71
            mOwnerUid=1000 showForAllUsers=false package=com.android.settings appop=NONE
            mAttrs={(0,0)(fillxfill) sim={adjust=resize forwardNavigation} ty=BASE_APPLICATION wanim=0x10302f2
              pfl=NO_MOVE_ANIMATION FORCE_DRAW_STATUS_BAR_BACKGROUND HIDE_NON_SYSTEM_OVERLAY_WINDOWS USE_BLAST FIT_INSETS_CONTROLLED
            mViewVisibility=0x0 mHaveFrame=true mObscured=false
            mHasSurface=true isReadyForDisplay()=true mWindowRemovalAllowed=false
            isVisible=true
          Window #10 Window{9b87880 u0 FloatDeck:window:com.android.settings}:
            mDisplayId=0 rootTaskId=1 mSession=Session{fc8b836 4107:u0a10192} mClient=android.os.BinderProxy@d5cb103
            mOwnerUid=10192 showForAllUsers=false package=com.haruzakinatari.floatdeck appop=SYSTEM_ALERT_WINDOW
            mAttrs={(103,408)(873x1448) gr=TOP START CENTER sim={adjust=pan} layoutInDisplayCutoutMode=always ty=APPLICATION_OVERLAY fmt=TRANSLUCENT
              pfl=USE_BLAST FIT_INSETS_CONTROLLED
            mViewVisibility=0x0 mHaveFrame=true mObscured=false
            mPolicyVisibility=false mLegacyPolicyVisibilityAfterAnim=false mAppOpVisibility=true parentHidden=false mPermanentlyHidden=false mHiddenWhileSuspended=false mForceHideNonSystemOverlayWindow=true
            mHasSurface=true isReadyForDisplay()=false mWindowRemovalAllowed=false
            isVisible=false
    """.trimIndent()

    // The keyboard of the same emulator, shown.
    private val keyboard = """
          Window #12 Window{8afbc18 u0 InputMethod}:
            mDisplayId=0 rootTaskId=1 mSession=Session{151c5d9 1553:u0a10140} mClient=android.os.BinderProxy@8cee3fb
            mOwnerUid=10140 showForAllUsers=false package=com.google.android.inputmethod.latin appop=NONE
            mViewVisibility=0x0 mHaveFrame=true mObscured=false
            mGivenContentInsets=[0,1372][0,0] mGivenVisibleInsets=[0,0][0,0]
            mHasSurface=true isReadyForDisplay()=true mWindowRemovalAllowed=false
            Frames: parent=[0,128][1080,2400] display=[0,128][1080,2400] frame=[0,128][1080,2400] last=[0,128][1080,2400]
    """.trimIndent()

    // Settings was moved to the phone's screen. The last window in the list is an app that is still
    // floating, and the system repeats the hiding window after it.
    private val dumpWithHidingSection = """
        WINDOW MANAGER WINDOWS (dumpsys window windows)
          Window #11 Window{5d0dc47 u0 com.google.android.documentsui/com.android.documentsui.files.FilesActivity}:
            mDisplayId=4 rootTaskId=13 mSession=Session{50be3e4 3279:u0a10099} mClient=android.os.BinderProxy@a1b2c3
            mOwnerUid=10099 showForAllUsers=false package=com.google.android.documentsui appop=NONE
            mViewVisibility=0x0 mHaveFrame=true mObscured=false
            mHasSurface=true isReadyForDisplay()=true mWindowRemovalAllowed=false

          Hiding System Alert Windows:
          #0 Window{9dc7a56 u0 com.android.settings/com.android.settings.Settings}:
            mDisplayId=0 rootTaskId=14 mSession=Session{d2d9066 7905:1000} mClient=android.os.BinderProxy@e6dc71
            mOwnerUid=1000 showForAllUsers=false package=com.android.settings appop=NONE
              pfl=NO_MOVE_ANIMATION FORCE_DRAW_STATUS_BAR_BACKGROUND HIDE_NON_SYSTEM_OVERLAY_WINDOWS USE_BLAST
            mViewVisibility=0x0 mHaveFrame=true mObscured=false
            mHasSurface=true isReadyForDisplay()=true mWindowRemovalAllowed=false
    """.trimIndent()

    @Test
    fun doesNotBlameTheLastWindowForTheSectionAfterTheList() {
        assertEquals(emptyList<WindowDump.OverlayBlocker>(), WindowDump.read(dumpWithHidingSection).blockers)
    }

    @Test
    fun findsTheScreenThatHidesOverlays() {
        val state = WindowDump.read(dump)
        assertEquals(listOf(WindowDump.OverlayBlocker(2, "com.android.settings")), state.blockers)
        assertEquals(0, state.keyboardTop)
    }

    @Test
    fun ignoresWindowsThatAreNotShowing() {
        val hidden = dump.replace("mViewVisibility=0x0 ", "mViewVisibility=0x8 ")
        assertEquals(emptyList<WindowDump.OverlayBlocker>(), WindowDump.read(hidden).blockers)
    }

    @Test
    fun findsWhereTheKeyboardStarts() {
        assertEquals(1500, WindowDump.read("$dump\n$keyboard").keyboardTop)
        val closed = keyboard.replace("mHasSurface=true", "mHasSurface=false")
        assertEquals(0, WindowDump.read("$dump\n$closed").keyboardTop)
    }
}
