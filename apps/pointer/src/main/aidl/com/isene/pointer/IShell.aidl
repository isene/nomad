package com.isene.pointer;

// The helper that runs under Shizuku. It only reads. See Shell.kt.
interface IShell {
    // Shizuku calls this code to end the helper.
    void destroy() = 16777114;
    // A folder's items, one a line: name, 1 for a folder or 0, bytes,
    // seconds since 1970, split by tabs. Null when it cannot be read.
    String list(String dir) = 1;
    // A file, open for reading. Null when it cannot be opened.
    ParcelFileDescriptor open(String path) = 2;
}
