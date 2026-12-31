import AVFoundation
import CoreMotion

/// Flip the phone face down = stop the alert sound (like Android). Works only while the app is open:
/// iOS plays the sound of a closed app itself and gives us no way to stop it.
final class FlipStop: NSObject, AVAudioPlayerDelegate {
    static let shared = FlipStop()
    private let motion = CMMotionManager()
    private var player: AVAudioPlayer?
    private var wasUp = false
    var isOn: Bool { player != nil }

    /// Plays the alert sound; false if the file is missing (then iOS plays it as usual).
    func play(_ name: String) -> Bool {
        let base = (name as NSString).deletingPathExtension, ext = (name as NSString).pathExtension
        guard let url = OwnSound.file(name) ?? Bundle.main.url(forResource: base, withExtension: ext.isEmpty ? nil : ext),
              let p = try? AVAudioPlayer(contentsOf: url) else { return false }
        stop()
        // Keep our own radio / recitation session as it is; only set it when nothing of ours is playing
        let ss = AVAudioSession.sharedInstance()
        if ss.category != .playback { try? ss.setCategory(.playback) }
        try? ss.setActive(true)
        p.delegate = self
        guard p.play() else { return false }
        player = p
        watch()
        return true
    }

    func stop() {
        motion.stopAccelerometerUpdates()
        player?.stop(); player = nil
    }

    func audioPlayerDidFinishPlaying(_ p: AVAudioPlayer, successfully flag: Bool) { stop() }

    /// Only a real flip counts: the phone must be face up first, then face down.
    private func watch() {
        guard motion.isAccelerometerAvailable else { return }
        wasUp = false
        motion.accelerometerUpdateInterval = 0.2
        motion.startAccelerometerUpdates(to: .main) { [weak self] d, _ in
            guard let self, let z = d?.acceleration.z else { return }
            if z < -0.6 { self.wasUp = true }                  // screen facing up
            else if z > 0.8 && self.wasUp { self.stop() }      // screen facing down
        }
    }
}
