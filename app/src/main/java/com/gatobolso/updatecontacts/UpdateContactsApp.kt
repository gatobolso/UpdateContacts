package com.gatobolso.updatecontacts

import android.app.Application
import com.topjohnwu.superuser.Shell

class UpdateContactsApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(15)
        )
    }
}
