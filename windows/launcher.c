#define UNICODE
#include <windows.h>
#include <wchar.h>

int WINAPI WinMain(HINSTANCE instance, HINSTANCE prior, LPSTR args, int show) {
    wchar_t base[4096], exe[4200];
    DWORD n = GetModuleFileNameW(NULL, base, 4096);
    if (!n || n >= 4096) return 1;
    *wcsrchr(base, L'\\') = 0;
    swprintf(exe, 4200, L"%ls\\python\\pythonw.exe", base);
    wchar_t cmd[] = L"pythonw.exe -IB app.py";
    STARTUPINFOW start = {0}; start.cb = sizeof(start);
    PROCESS_INFORMATION process = {0};
    if (!CreateProcessW(exe, cmd, NULL, NULL, FALSE, 0, NULL, base, &start, &process)) {
        MessageBoxW(NULL, L"Extract the entire ZIP before starting Fn².", L"Fn²", MB_ICONERROR);
        return 1;
    }
    CloseHandle(process.hThread);
    CloseHandle(process.hProcess);
    return 0;
}
