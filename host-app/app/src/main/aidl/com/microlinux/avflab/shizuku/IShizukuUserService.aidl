package com.microlinux.avflab.shizuku;

interface IShizukuUserService {
    void destroy() = 16777114;
    String prepareFiles() = 1;
    String createIdsig() = 2;
    String startVm(int memMib, int storageMib) = 3;
    String listVm() = 4;
    String runProbe(String command) = 5;
    String copyLogs() = 6;
    String stopVm() = 7;
    String preflight() = 8;
    boolean vmAlive() = 9;
    int getServiceVersion() = 10;
}
