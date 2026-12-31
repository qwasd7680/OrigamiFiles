package com.origami.files.data.install;

import android.content.IntentSender;
import android.os.ParcelFileDescriptor;

interface IInstallService {
    // Dhizuku reserves IDs 1 and 2 for its lifecycle callbacks.
    void install(String packageName, in long[] sizes, in ParcelFileDescriptor stream,
                 in IntentSender result) = 10;
    void writeObbs(String packageName, in String[] names, in long[] sizes, in long[] checksums,
                   in ParcelFileDescriptor stream) = 11;
    void destroy() = 16777114;
}
