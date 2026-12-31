// Only Caps Lock and standalone Right Ctrl need special handling. Other
// shortcuts use RegisterHotKey. Never send key data to the app, only a toggle.
#include "tap.h"
#include <windows.h>
static HHOOK hook;
static HANDLE thread, ready;
static DWORD listener, owner;
static UINT selected;
static Tap tap;
static LRESULT CALLBACK shortcut(int code, WPARAM msg, LPARAM param) {
    if (code == HC_ACTION) {
        const KBDLLHOOKSTRUCT *event = (const KBDLLHOOKSTRUCT *)param;
        if (!(event->flags & LLKHF_INJECTED)) {
            BOOL down = msg == WM_KEYDOWN || msg == WM_SYSKEYDOWN;
            BOOL matches = event->vkCode == selected;
            BOOL modified = matches && down && ((GetAsyncKeyState(VK_LCONTROL) | GetAsyncKeyState(VK_MENU) |
                GetAsyncKeyState(VK_SHIFT) | GetAsyncKeyState(VK_LWIN) | GetAsyncKeyState(VK_RWIN) |
                (selected == VK_CAPITAL ? GetAsyncKeyState(VK_RCONTROL) : 0)) & 0x8000);
            if (tap_event(&tap,matches,down,modified)) PostThreadMessageW(owner,WM_HOTKEY,1,0);
            if (matches && selected == VK_CAPITAL) return 1;
        }
    }
    return CallNextHookEx(NULL,code,msg,param);
}
static DWORD WINAPI observe(void *unused) {
    MSG msg;
    PeekMessageW(&msg,NULL,0,0,PM_NOREMOVE);
    HMODULE module = NULL;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                       (LPCWSTR)shortcut, &module);
    hook = SetWindowsHookExW(WH_KEYBOARD_LL,shortcut,module,0);
    SetEvent(ready);
    if (hook) {
        while (GetMessageW(&msg,NULL,0,0)>0) DispatchMessageW(&msg);
        UnhookWindowsHookEx(hook);
    }
    return 0;
}
__declspec(dllexport) void releaseShortcut(void) {
    if (!thread) return;
    PostThreadMessageW(listener,WM_QUIT,0,0);
    WaitForSingleObject(thread,INFINITE);
    CloseHandle(thread); thread=NULL; hook=NULL;
}
__declspec(dllexport) int specialShortcut(UINT vk) {
    if (thread || (vk != VK_RCONTROL && vk != VK_CAPITAL)) return 0;
    selected=vk; tap=(Tap){0}; owner=GetCurrentThreadId();
    ready=CreateEventW(NULL,TRUE,FALSE,NULL);
    if (!ready) return 0;
    thread=CreateThread(NULL,0,observe,NULL,0,&listener);
    if (thread) WaitForSingleObject(ready,INFINITE);
    CloseHandle(ready);
    if (!hook) { releaseShortcut(); return 0; }
    return 1;
}
