#if DEBUG
import WebKit
/// TEMP branch only: walks through the app by itself while the simulator records the screen for the App Store video.
@MainActor enum Film {
    static var on: Bool { UserDefaults.standard.bool(forKey: "film") }
    static var web: WKWebView? { RadioBridge.shared.webView }
    static func mark(_ s: String) { print("FILM \(Date().timeIntervalSince1970) \(s)"); fflush(stdout) }
    static func js(_ s: String) async {
        let r = try? await web?.evaluateJavaScript("(function(){try{var r=(function(){\(s)})();return String(r)}catch(e){return 'ERR '+e}})()")
        if let r = r as? String, r != "undefined" { mark("JS \(r)") }
    }
    static func wait(_ s: Double) async { try? await Task.sleep(nanoseconds: UInt64(s * 1e9)) }
    static let later = "[...document.querySelectorAll('button')].filter(b=>b.offsetParent&&/لاحق|Later|Not now|ليس الآن|حسن|Got it/.test(b.innerText)).forEach(b=>b.click());"
    static let list = "return [...document.querySelectorAll('button,a')].filter(b=>b.offsetParent).map(b=>(b.id||b.className)+':'+b.innerText.trim().slice(0,16)).join(',').slice(0,900)"
    static func open(_ p: String, _ secs: Double) async {
        await js("location.href='\(p)'"); for _ in 0..<Int(secs / 2) { await wait(2); await js(later) }; await wait(2)
    }
    static func start() {
        guard on else { return }
        let lang = UserDefaults.standard.string(forKey: "filmLang") ?? "ar"
        Task {
            for _ in 0..<60 {   // the first page can be slow
                await wait(1)
                let r = try? await web?.evaluateJavaScript("(function(){try{if(document.readyState!='complete'||location.pathname!='/')return 'no';localStorage.setItem('lang','\(lang)');localStorage.setItem('langAsked','1');localStorage.setItem('tourDone','1');localStorage.setItem('iosTip','1');return 'ok'}catch(e){return 'no'}})()")
                if r as? String == "ok" { mark("lang ok"); break }
            }
            await wait(3)
            // Every page once, so all is loaded before the real take
            await open("/quran/", 25); await js(list); await open("/baqiyat/", 8); await js(list); await open("/", 14); await js(list)
            mark("main"); await wait(16)   // the recorder starts here
            mark("services"); await js("document.getElementById('modeBtn').click()"); await wait(4)
            mark("times"); await js("document.querySelector('[data-fold=\"timesSec\"]').click()"); await wait(5)
            await js("var x=document.getElementById('timesSec');x.scrollBy({top:260,behavior:'smooth'})"); await wait(4)
            mark("radio"); await js("document.querySelector('[data-fold=\"radSec\"]').click()"); await wait(0.2); await js("document.getElementById('radSec').scrollTop=0;document.getElementById('rList').scrollTop=0"); await wait(6)
            await open("/quran/", 12)
            await js("go(2)"); await wait(4)
            mark("quran"); await wait(3); await js("turn(1)"); await wait(3); await js("turn(1)"); await wait(4)
            await open("/baqiyat/", 8)
            mark("dhikr"); await wait(2)
            for k in 0..<12 { await js("var a=document.querySelectorAll('#ph [data-k]');a[\(k) % a.length].click()"); await wait(0.6) }
            await wait(3)
            mark("END")
        }
    }
}
#endif
