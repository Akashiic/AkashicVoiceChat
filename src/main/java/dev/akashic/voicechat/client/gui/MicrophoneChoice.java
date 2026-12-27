package dev.akashic.voicechat.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.VoiceClientHolder;
import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDeviceInfo;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/** The microphone list of a screen. The saved microphone stays in it while it is not connected. */
final class MicrophoneChoice {

    private final List<AudioCaptureDeviceInfo> devices = new ArrayList<>(AudioCaptureBackends.listDevices());
    private final int savedIndex;
    private final boolean savedConnected;
    private int index;

    MicrophoneChoice() {
        String saved = AkashicVoiceChatConfig.selectedMicDevice();
        AudioCaptureDeviceInfo device = AudioCaptureBackends.find(saved, devices);
        savedConnected = device != null;
        if (device == null) {
            String name = saved.substring(saved.indexOf(':') + 1);
            device = new AudioCaptureDeviceInfo(saved, name.isEmpty() ? saved : name);
            devices.add(device);
        }
        savedIndex = devices.indexOf(device);
        index = savedIndex;
    }

    void step(int direction) {
        index = Math.floorMod(index + direction, devices.size());
    }

    String id() {
        return devices.get(index)
            .id();
    }

    String label() {
        if (id().isEmpty()) return I18n.format("akashicvoicechat.gui.set.micAuto");
        String name = devices.get(index)
            .displayName();
        if (index == savedIndex && !savedConnected) return I18n.format("akashicvoicechat.gui.set.micAbsent", name);
        return name;
    }

    String position() {
        return (index + 1) + " / " + devices.size();
    }

    /** Saves only what the player changed. Release the test device first, or live voice may find it busy. */
    void apply() {
        if (index != savedIndex) AkashicVoiceChatConfig.setSelectedMicDevice(id());
        AkashicVoiceChatConfig.save();
        VoiceClientHolder.notifyMicChanged();
    }

    /** What the test opened, for the player, or null while nothing is open. */
    static String inUse(MicLevelMonitor monitor) {
        String device = monitor.deviceName();
        if (device == null) return null;
        if (AudioCaptureBackends.isUnnamedDefault(device)) {
            device = I18n.format("akashicvoicechat.gui.set.speakerUnknown");
        }
        return I18n.format("akashicvoicechat.gui.set.micInUse", device);
    }
}
