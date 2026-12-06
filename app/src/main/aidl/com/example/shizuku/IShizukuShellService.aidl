package com.example.shizuku;

interface IShizukuShellService {
    String exec(in String[] argv, int timeoutMs);
    int getUid();
    void destroy();
}
