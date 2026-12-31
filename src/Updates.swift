import Cocoa
import Sparkle

@MainActor final class Updates: NSObject, SPUUpdaterDelegate {
    private var controller: SPUStandardUpdaterController?
    private var occupied: () -> Bool = { false }
    private let daily = NSMenuItem(title:"Проверять раз в сутки",action:#selector(toggle),keyEquivalent:"")
    private(set) var installPending = false

    func attach(to menu:NSMenu) {
        menu.addItem(withTitle:"Проверить обновления…",action:#selector(check),keyEquivalent:"").target = self
        daily.target=self; menu.addItem(daily)
    }
    func start(occupied:@escaping () -> Bool) {
        self.occupied=occupied
        let updater=SPUStandardUpdaterController(startingUpdater:true,updaterDelegate:self,userDriverDelegate:nil)
        controller=updater
        daily.state=updater.updater.automaticallyChecksForUpdates ? .on : .off
    }
    @objc private func toggle() {
        guard let updater=controller?.updater else { return }
        updater.automaticallyChecksForUpdates.toggle()
        daily.state=updater.automaticallyChecksForUpdates ? .on : .off
    }
    @objc private func check() {
        guard !occupied(), let controller, controller.updater.canCheckForUpdates else { NSSound.beep(); return }
        controller.checkForUpdates(nil)
    }
    func updater(_ updater:SPUUpdater, shouldPostponeRelaunchForUpdate item:SUAppcastItem, untilInvokingBlock installHandler:@escaping () -> Void) -> Bool {
        guard occupied() else { return false }
        installPending=true
        Task { @MainActor in
            while occupied() { try? await Task.sleep(for:.milliseconds(250)) }
            installHandler()
            installPending=false
        }
        return true
    }
}
