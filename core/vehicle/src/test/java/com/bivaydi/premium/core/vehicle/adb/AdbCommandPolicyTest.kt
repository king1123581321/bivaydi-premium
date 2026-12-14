package com.bivaydi.premium.core.vehicle.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbCommandPolicyTest {
    private val own = "com.bivaydi.premium"
    private val listener = "com.bivaydi.premium.feature.media.NowPlayingListenerService"
    private val policy = AdbCommandPolicy(
        ownPackage = own,
        ownPid = { 4242 },
        dynamicProtected = { setOf("com.touchtype.swiftkey", "com.example.home") },
    )

    private fun allowed(c: String) = assertTrue("kabul edilmeliydi: '$c'", policy.isAllowed(c))
    private fun rejected(c: String) = assertFalse("reddedilmeliydi: '$c'", policy.isAllowed(c))

    @Test fun acceptsWhitelist() {
        listOf(
            "id -u",
            "cmd notification allow_listener $own/$listener",
            "cmd notification disallow_listener $own/$listener",
            "appops set $own GET_USAGE_STATS allow",
            "appops set $own GET_USAGE_STATS default",
            "appops set $own SYSTEM_ALERT_WINDOW allow",
            "settings get global window_animation_scale",
            "settings put global window_animation_scale 0.5",
            "settings put global transition_animation_scale 0",
            "settings put global animator_duration_scale 1.0",
            "settings put global animator_duration_scale 1",
            "am kill com.spotify.music",
            "am kill com.waze",
            "pm trim-caches 4096G",
            "pm trim-caches 500M",
            "pm trim-caches 1024",
            "dumpsys meminfo",
            "dumpsys meminfo -c",
            "dumpsys activity processes",
            "cat /proc/meminfo",
            "pm list packages -3",
            "logcat -d --pid=4242",
        ).forEach(::allowed)
    }

    @Test fun builderCommandsAreAllowed() {
        allowed(AdbCommandPolicy.allowListener(own))
        allowed(AdbCommandPolicy.disallowListener(own))
        allowed(AdbCommandPolicy.allowUsageStats(own))
        allowed(AdbCommandPolicy.allowOverlay(own))
        allowed(AdbCommandPolicy.RESOLVE_HOME)
        com.bivaydi.premium.core.vehicle.memory.AnimationScales.KEYS.forEach { k ->
            listOf(0f, 0.5f, 1f).forEach { v ->
                allowed(com.bivaydi.premium.core.vehicle.memory.AnimationScales.putCommand(k, com.bivaydi.premium.core.vehicle.memory.AnimationScales.format(v)))
            }
        }
    }

    @Test fun resolveHomeIsExactMatchOnly() {
        rejected("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER")
        rejected("cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME")
        rejected("cmd package set-home-activity com.bivaydi.premium/.MainActivity")
        rejected("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME com.x")
        rejected("cmd package list packages")
    }

    @Test fun rejectsInjection() {
        val base = "am kill com.spotify.music"
        listOf(
            "$base; reboot",
            "$base;reboot",
            "$base && reboot",
            "$base & reboot",
            "$base | sh",
            "$base || reboot",
            "$base\nreboot",
            "$base\rreboot",
            "$base\treboot",
            "am kill `reboot`",
            "am kill \$(reboot)",
            "am kill com.spotify.music > /sdcard/x",
            "am kill com.spotify.music < /dev/null",
            "am kill 'com.spotify.music'",
            "am kill \"com.spotify.music\"",
            "am kill com.spotify.music\\",
            "am kill com.spotify.music#",
            "am kill com.spotify.*",
            "cat /proc/meminfo; cat /data/system/x",
            "logcat -d --pid=4242;id",
            "settings put global window_animation_scale 0.5;setprop a b",
            "settings put global window_animation_scale \$X",
            "id -u\u0000reboot",
            "cmd notification allow_listener $own/$listener\nreboot",
        ).forEach(::rejected)
    }

    @Test fun rejectsForbiddenCommands() {
        listOf(
            "",
            " ",
            "reboot",
            "reboot bootloader",
            "setprop service.adb.tcp.port 5555",
            "setprop persist.sys.x 1",
            "service call autoservice 7 i32 1013 i32 -1807745016",
            "service call autoservice 6 i32 1 i32 2",
            "cmd car_service inject-vhal-event 0x11600207 1",
            "pm uninstall com.spotify.music",
            "pm uninstall -k --user 0 com.byd.launcher",
            "pm disable-user com.byd.launcher",
            "pm disable com.spotify.music",
            "pm clear com.spotify.music",
            "pm grant com.other.app android.permission.WRITE_SECURE_SETTINGS",
            "pm grant $own android.permission.WRITE_SECURE_SETTINGS",
            "rm -rf /sdcard",
            "rm /data/local/tmp/x",
            "input tap 100 100",
            "input keyevent 26",
            "am start -n com.byd.x/.Main",
            "am force-stop com.spotify.music",
            "am broadcast -a com.byd.x",
            "sh -c id",
            "su",
            "cat /data/system/packages.xml",
            "cat /proc/1/environ",
            "logcat -d",
            "logcat -d --pid=1",
            "logcat --pid=4242",
            "dumpsys",
            "dumpsys car_service",
            "dumpsys meminfo com.byd.x",
            "dumpsys activity",
            "pm list packages",
            "pm list packages -s",
            "pm trim-caches 0",
            "pm trim-caches 4096T",
            "pm trim-caches -1",
            "settings put global adb_enabled 0",
            "settings put secure enabled_notification_listeners x",
            "settings put system window_animation_scale 0.5",
            "settings put global window_animation_scale 11",
            "settings put global window_animation_scale -1",
            "settings put global window_animation_scale 0.555",
            "settings put global window_animation_scale abc",
            "settings get global adb_enabled",
            "settings get secure android_id",
            "appops set com.other.app GET_USAGE_STATS allow",
            // Yüzen panel izni yalnız kendi paketimiz için (başka uygulamaya üstte çizme izni verilemez).
            "appops set com.other.app SYSTEM_ALERT_WINDOW allow",
            "appops set $own SYSTEM_ALERT_WINDOW deny",
            "appops set $own SYSTEM_ALERT_WINDOW allow com.other.app",
            "appops set $own PROJECT_MEDIA allow",
            "appops set $own RUN_IN_BACKGROUND allow",
            "appops set $own GET_USAGE_STATS deny",
            "cmd notification allow_listener com.evil/com.evil.Listener",
            "cmd notification allow_listener $own/com.bivaydi.premium.Other",
            "cmd notification allow_assistant $own/$listener",
            "id",
            "id  -u",
            " id -u",
            "id -u ",
            "ID -u",
            "x".repeat(300),
        ).forEach(::rejected)
    }

    @Test fun rejectsProtectedPackagesForKill() {
        listOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.byd.launcher",
            "com.byd.autoservice",
            "com.bydauto.radio",
            "com.google.android.gms",
            "com.google.android.gms.persistent",
            "com.shihab.diplay",
            "io.github.overdrive.app",
            "com.example.OverDrive",
            "com.bivaydi.premium",
            "com.touchtype.swiftkey",
            "com.example.home",
            "com.google.android.inputmethod.latin",
            "com.some.launcher",
            "com.carlinkit.app",
            "com.qualcomm.qti.x",
        ).forEach { pkg ->
            assertTrue(pkg, policy.isProtected(pkg))
            rejected("am kill $pkg")
        }
        // Geçersiz paket adı
        listOf("am kill -9", "am kill com", "am kill 1com.x.y", "am kill com..x", "am kill com.x y").forEach(::rejected)
    }

    @Test fun protectedListPure() {
        assertTrue(AdbProtectedPackages.isProtected("com.byd.cluster", own))
        assertTrue(AdbProtectedPackages.isProtected("com.my.ime", own, setOf("com.my.ime")))
        assertFalse(AdbProtectedPackages.isProtected("com.spotify.music", own))
        assertFalse(AdbProtectedPackages.isProtected("com.netflix.mediaclient", own))
    }

    @Test fun logcatNeedsKnownPid() {
        val noPid = AdbCommandPolicy(own) // ownPid = -1
        assertFalse(noPid.isAllowed("logcat -d --pid=-1"))
        assertFalse(noPid.isAllowed("logcat -d --pid=4242"))
    }

    @Test fun verdictReason() {
        val v = policy.check("reboot")
        assertTrue(v is AdbCommandPolicy.Verdict.Rejected)
        assertEquals(AdbCommandPolicy.Verdict.Allowed, policy.check("id -u"))
    }

    @Test fun bydAutoGrantOnlyOwnPackageAndDeclaredPermissions() {
        allowed("pm grant $own android.permission.BYDAUTO_STATISTIC_COMMON")
        allowed("pm grant $own android.permission.BYDAUTO_GEARBOX_COMMON")
        allowed("pm grant $own android.permission.BYDAUTO_AC_SET")
        assertEquals("pm grant $own android.permission.BYDAUTO_TYRE_GET", AdbCommandPolicy.grantBydAuto(own, "android.permission.BYDAUTO_TYRE_GET"))
        // Başka paket, sürüş dinamiği SET izni, bildirilmemiş izin, revoke, fazladan belirteç
        rejected("pm grant com.other.app android.permission.BYDAUTO_STATISTIC_COMMON")
        rejected("pm grant $own android.permission.BYDAUTO_GEARBOX_SET")
        rejected("pm grant $own android.permission.BYDAUTO_SPEED_SET")
        rejected("pm grant $own android.permission.BYDAUTO_ADAS_COMMON")
        rejected("pm grant $own android.permission.BYDAUTO_TEST_SET")
        rejected("pm revoke $own android.permission.BYDAUTO_STATISTIC_COMMON")
        rejected("pm grant --user 0 $own android.permission.BYDAUTO_STATISTIC_COMMON")
        rejected("pm grant $own android.permission.BYDAUTO_STATISTIC_COMMON android.permission.BYDAUTO_AC_SET")
        rejected("pm grant $own android.permission.BYDAUTO_STATISTIC_COMMON;reboot")
        assertEquals(null, AdbCommandPolicy.grantBydAuto(own, "android.permission.BYDAUTO_GEARBOX_SET"))
    }
}
