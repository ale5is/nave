package com.pavo.gamebooster;

interface IDisplayCommandService {
    String execute(String command, long timeoutMs);
    void destroy() = 16777114;
}
