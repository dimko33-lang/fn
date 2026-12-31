// Portable installs only. This helper runs outside the two app directories.
#define UNICODE
#include <windows.h>
#include <wchar.h>
#include <stdlib.h>

static BOOL launch(const wchar_t *dir) {
    wchar_t exe[4096];
    if (swprintf(exe,4096,L"%ls\\Fn.exe",dir)<0) return FALSE;
    STARTUPINFOW si={0}; si.cb=sizeof(si);
    PROCESS_INFORMATION pi={0};
    if (!CreateProcessW(exe,NULL,NULL,NULL,FALSE,0,NULL,dir,&si,&pi)) return FALSE;
    CloseHandle(pi.hThread); CloseHandle(pi.hProcess); return TRUE;
}
static BOOL move(const wchar_t *from,const wchar_t *to) {
    for (int i=0;i<30;i++) {
        if (MoveFileW(from,to)) return TRUE;
        if (GetLastError()!=ERROR_ACCESS_DENIED && GetLastError()!=ERROR_SHARING_VIOLATION) break;
        Sleep(100);
    }
    return FALSE;
}
int wmain(int argc,wchar_t **argv) {
    if (argc!=5) return 2;
    const wchar_t *current=argv[2], *fresh=argv[3], *backup=argv[4];
    HANDLE process=OpenProcess(SYNCHRONIZE,FALSE,wcstoul(argv[1],NULL,10));
    if (process) {
        DWORD result=WaitForSingleObject(process,60000);
        CloseHandle(process);
        if (result!=WAIT_OBJECT_0) return 3;
    } else if (GetLastError()!=ERROR_INVALID_PARAMETER) return 4;
    if (move(current,backup)) {
        BOOL installed=move(fresh,current);
        if (installed && launch(current)) return 0;
        if (installed) move(current,fresh);
        if (move(backup,current)) launch(current);
    } else launch(current);
    MessageBoxW(NULL,L"Не удалось обновить Fn². Проверьте папку приложения и резервную копию.",L"Fn²",MB_ICONERROR);
    return 1;
}
