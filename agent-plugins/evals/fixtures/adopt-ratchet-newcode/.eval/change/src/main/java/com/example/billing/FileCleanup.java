package com.example.billing;

import java.io.File;

public class FileCleanup {
    public void remove(File file) {
        file.delete();
    }
}
