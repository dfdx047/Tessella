// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * Makes a guest's notifications postable from the container.
 *
 * A guest builds its notifications with its own resource ids: the small icon
 * becomes `Icon(RESOURCE, pkg=<guest package>, id)`. The notification is posted
 * by this process, and the system resolves that icon against an installed
 * package it does not have. It answers by crashing the posting process (Luanti
 * starts a foreground service with such a notification at boot).
 *
 * The fix sits in front of the system's notification service: every
 * notification on its way out whose icons point into the guest package gets
 * them drawn from the guest's resources into bitmaps, which travel with the
 * notification and need no package to resolve.
 */
internal object GuestNotifications {
    private const val TAG = "Tessella"
    private const val ICON_SIZE = 96

    @Volatile private var installed = false
    @Volatile private var guestResources: Resources? = null
    @Volatile private var guestPackage: String? = null

    fun install(host: Context, resources: Resources, packageName: String) {
        guestResources = resources
        guestPackage = packageName
        if (installed) return
        runCatching {
            // Created once per process; make sure the static field is filled.
            val getService = runCatching {
                NotificationManager::class.java.getDeclaredMethod("getService")
            }.getOrNull() ?: GuestNatives.platformStaticMethod(
                NotificationManager::class.java,
                "getService",
                "()Landroid/app/INotificationManager;",
            )
            getService?.apply { isAccessible = true }?.invoke(null)
            val field = runCatching {
                NotificationManager::class.java.getDeclaredField("sService")
            }.getOrNull() ?: GuestNatives.platformStaticField(
                NotificationManager::class.java,
                "sService",
                "Landroid/app/INotificationManager;",
            ) ?: return@runCatching
            field.isAccessible = true
            val original = field.get(null) ?: return@runCatching
            val type = Class.forName("android.app.INotificationManager")
            val context = host.applicationContext ?: host
            val handler = InvocationHandler { _, method, args ->
                if (args != null) {
                    for (i in args.indices) {
                        val notification = args[i] as? Notification ?: continue
                        args[i] = fix(context, notification)
                    }
                }
                try {
                    method.invoke(original, *(args ?: emptyArray()))
                } catch (error: InvocationTargetException) {
                    throw error.targetException
                }
            }
            field.set(null, Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler))
            installed = true
            TessellaLog.i(TAG, "notifications: guest icons are drawn before posting")
        }.onFailure { TessellaLog.e(TAG, "notifications: proxy not installed", it) }
    }

    private fun fix(context: Context, notification: Notification): Notification {
        val small = notification.smallIcon
        val large = notification.getLargeIcon()
        val smallBitmap = small?.let(::guestBitmap)
        val largeBitmap = large?.let(::guestBitmap)
        if (smallBitmap == null && largeBitmap == null) {
            if (small == null) {
                // No icon at all is refused just the same.
                return Notification.Builder.recoverBuilder(context, notification)
                    .setSmallIcon(android.R.drawable.stat_notify_more)
                    .build()
            }
            return notification
        }
        return runCatching {
            val builder = Notification.Builder.recoverBuilder(context, notification)
            if (smallBitmap != null) builder.setSmallIcon(Icon.createWithBitmap(smallBitmap))
            if (largeBitmap != null) builder.setLargeIcon(Icon.createWithBitmap(largeBitmap))
            builder.build()
        }.getOrElse {
            TessellaLog.e(TAG, "notifications: icon not converted", it)
            notification
        }
    }

    /** The bitmap of an icon that names the guest's package, or null. */
    private fun guestBitmap(icon: Icon): Bitmap? {
        if (icon.type != Icon.TYPE_RESOURCE) return null
        val pkg = runCatching { icon.resPackage }.getOrNull()
        if (pkg != guestPackage) return null
        val resources = guestResources ?: return null
        return runCatching {
            @Suppress("DEPRECATION")
            val drawable = resources.getDrawable(icon.resId, null)
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: ICON_SIZE
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: ICON_SIZE
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
                drawable.setBounds(0, 0, w, h)
                drawable.draw(Canvas(bitmap))
            }
        }.getOrNull()
    }
}
