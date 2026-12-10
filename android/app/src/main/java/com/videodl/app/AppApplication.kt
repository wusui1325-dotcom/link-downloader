package com.videodl.app

import android.app.Application

/**
 * Lightweight Application subclass replacing Chaquopy's PyApplication.
 * Defers Python 3.13 interpreter startup out of Application.onCreate() so the
 * first Compose frame renders immediately without main-thread blocking.
 */
class AppApplication : Application()
