package com.glass.launcher

import android.app.admin.DeviceAdminReceiver

/** Empty receiver: the only policy requested is force-lock, used by "double tap to lock screen". */
class LockAdmin : DeviceAdminReceiver()
