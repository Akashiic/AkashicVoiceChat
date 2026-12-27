package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.acoustics.AcousticIntensity;
import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.audio.enhance.MicEnhancer;
import dev.akashic.voicechat.client.audio.enhance.MicVerdict;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.LevelMeterWidget;
import dev.akashic.voicechat.client.gui.widget.PercentSlider;
import dev.akashic.voicechat.client.gui.widget.ThresholdSlider;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/**
 * Detail settings screen — laid out top to bottom like a vertical stack of full-width
 * controls, similar to a typical voice-chat options menu.
 */
public class GuiVoiceChatSettings extends JadeScreen {

    private static final int BTN_NOISE = 100;
    private static final int BTN_ACTIVATION = 101;
    private static final int BTN_TEST_MIC = 102;
    private static final int BTN_3D_AUDIO = 103;
    private static final int BTN_SELECT_MIC = 104;
    private static final int BTN_SELECT_SPEAKER = 105;
    private static final int BTN_DONE = 106;

    private static final int BTN_THEME = 107;
    private static final int BTN_AMBIENCE = 108;
    private static final int BTN_AUTO_GAIN = 109;
    private final GuiScreen parent;

    public GuiVoiceChatSettings() {
        this(null);
    }

    public GuiVoiceChatSettings(GuiScreen parent) {
        this.parent = parent;
    }

    private PercentSlider volumeSlider;
    private PercentSlider micAmpSlider;
    private ThresholdSlider thresholdSlider;
    private GuiButton noiseBtn;
    private GuiButton activationBtn;
    private GuiButton testMicBtn;
    private GuiButton audio3dBtn;
    private GuiButton autoGainBtn;
    private int diagnosisY;
    private int diagnosisLines;

    private boolean micTesting;
    private MicLevelMonitor monitor;

    @Override
    protected int menuHeight() {
        return Math.min(height, 286);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int cx = width / 2;
        // The microphone test explains itself in two lines, or in less where the window is small.
        int spare = menuHeight() - 94;
        diagnosisLines = Math.clamp((spare - 8 * 14) / 10, 0, 2);
        int rowH = Math.max(14, (spare - 10 * diagnosisLines) / 8);
        int rowY = top() + 34;
        int btnW = Math.min(344, width - 36);

        volumeSlider = new PercentSlider(
            1,
            cx - btnW / 2,
            rowY,
            btnW,
            rowH,
            "akashicvoicechat.gui.set.volume",
            AkashicVoiceChatConfig.playbackVolume(),
            0.0,
            3.0);
        buttonList.add(volumeSlider);
        rowY += rowH + 3;

        micAmpSlider = new PercentSlider(
            2,
            cx - btnW / 2,
            rowY,
            btnW,
            rowH,
            "akashicvoicechat.gui.set.micAmp",
            AkashicVoiceChatConfig.micAmplification(),
            0.0,
            3.0);
        buttonList.add(micAmpSlider);
        rowY += rowH + 3;

        int halfW = (btnW - 4) / 2;
        noiseBtn = new IconButton(BTN_NOISE, cx - btnW / 2, rowY, halfW, rowH, noiseLabel());
        buttonList.add(noiseBtn);
        autoGainBtn = new IconButton(BTN_AUTO_GAIN, cx - btnW / 2 + halfW + 4, rowY, halfW, rowH, autoGainLabel());
        buttonList.add(autoGainBtn);
        rowY += rowH + 3;

        activationBtn = new IconButton(BTN_ACTIVATION, cx - btnW / 2, rowY, halfW, rowH, activationLabel());
        buttonList.add(activationBtn);
        audio3dBtn = new IconButton(BTN_3D_AUDIO, cx - btnW / 2 + halfW + 4, rowY, halfW, rowH, audio3dLabel());
        buttonList.add(audio3dBtn);
        rowY += rowH + 3;

        thresholdSlider = new ThresholdSlider(3, cx - btnW / 2, rowY, btnW, rowH, AkashicVoiceChatConfig.thresholdDb());
        buttonList.add(thresholdSlider);
        rowY += rowH + 6;

        testMicBtn = new IconButton(BTN_TEST_MIC, cx - btnW / 2, rowY, btnW, rowH, Icon.MIC, testMicLabel());
        buttonList.add(testMicBtn);
        diagnosisY = rowY + rowH + 3;
        rowY += rowH + 3 + 10 * diagnosisLines;

        buttonList.add(
            new IconButton(
                BTN_SELECT_MIC,
                cx - btnW / 2,
                rowY,
                halfW,
                rowH,
                I18n.format("akashicvoicechat.gui.set.selectMic")));
        buttonList.add(
            new IconButton(
                BTN_SELECT_SPEAKER,
                cx - btnW / 2 + halfW + 4,
                rowY,
                halfW,
                rowH,
                I18n.format("akashicvoicechat.gui.set.selectSpeaker")));
        rowY += rowH + 3;
        buttonList.add(new IconButton(BTN_AMBIENCE, cx - btnW / 2, rowY, halfW, rowH, ambienceLabel()));
        buttonList.add(new IconButton(BTN_THEME, cx - btnW / 2 + halfW + 4, rowY, halfW, rowH, themeLabel()));
        showGain();

        buttonList.add(
            new IconButton(BTN_DONE, cx - 50, bottom() - 32, 100, 20, I18n.format("akashicvoicechat.gui.done"))
                .primary());
    }

    private String themeLabel() {
        return I18n.format("akashicvoicechat.gui.set.theme", AkashicVoiceChatConfig.useGeloIcons() ? "Gelo" : "Brisa");
    }

    private String noiseLabel() {
        return I18n.format("akashicvoicechat.gui.set.noiseReduction") + ": "
            + I18n.format(AkashicVoiceChatConfig.noiseReduction() ? "options.on" : "options.off");
    }

    private String autoGainLabel() {
        return I18n.format("akashicvoicechat.gui.set.autoGain") + ": "
            + I18n.format(AkashicVoiceChatConfig.automaticGain() ? "options.on" : "options.off");
    }

    /** Automatic gain takes over the microphone slider, and the test shows what it is doing. */
    private void showGain() {
        if (!AkashicVoiceChatConfig.automaticGain()) {
            micAmpSlider.hold(null);
            return;
        }
        String state = I18n.format("akashicvoicechat.gui.set.automatic");
        MicEnhancer.Report report = monitor != null ? monitor.report() : null;
        if (report != null && report.listening()) state += String.format(" (%+d dB)", Math.round(report.gainDb()));
        micAmpSlider.hold(state);
    }

    private String activationLabel() {
        return I18n.format("akashicvoicechat.gui.set.activation") + ": "
            + I18n.format("akashicvoicechat.gui.mode." + AkashicVoiceChatConfig.activationMode());
    }

    private String testMicLabel() {
        return I18n
            .format(micTesting ? "akashicvoicechat.gui.set.disableMicTest" : "akashicvoicechat.gui.set.enableMicTest");
    }

    private String audio3dLabel() {
        return I18n.format("akashicvoicechat.gui.set.audio3d") + ": "
            + I18n.format("akashicvoicechat.gui.set.audio3d." + AkashicVoiceChatConfig.audio3dMode());
    }

    private String ambienceLabel() {
        String state = AkashicVoiceChatConfig.environmentalAcoustics() ? AkashicVoiceChatConfig.acousticSettings()
            .intensity()
            .key() : "off";
        return I18n.format("akashicvoicechat.gui.set.ambience") + ": "
            + I18n.format("akashicvoicechat.gui.set.ambience." + state);
    }

    /** Off, subtle, natural, cinematic, and around again. */
    private static void nextAmbience() {
        AcousticIntensity[] levels = AcousticIntensity.values();
        int next = AkashicVoiceChatConfig.environmentalAcoustics() ? AkashicVoiceChatConfig.acousticSettings()
            .intensity()
            .ordinal() + 1 : 0;
        AkashicVoiceChatConfig.setEnvironmentalAcoustics(next < levels.length);
        if (next < levels.length) AkashicVoiceChatConfig.setAcousticIntensity(levels[next]);
        AkashicVoiceChatConfig.save();
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (btn == volumeSlider || btn == micAmpSlider || btn == thresholdSlider) return;

        switch (btn.id) {
            case BTN_THEME:
                AkashicVoiceChatConfig.setGeloIcons(!AkashicVoiceChatConfig.useGeloIcons());
                AkashicVoiceChatConfig.save();
                btn.displayString = themeLabel();
                break;
            case BTN_AMBIENCE:
                nextAmbience();
                btn.displayString = ambienceLabel();
                break;
            case BTN_NOISE:
                AkashicVoiceChatConfig.setNoiseReduction(!AkashicVoiceChatConfig.noiseReduction());
                AkashicVoiceChatConfig.save();
                noiseBtn.displayString = noiseLabel();
                break;
            case BTN_AUTO_GAIN:
                AkashicVoiceChatConfig.setAutomaticGain(!AkashicVoiceChatConfig.automaticGain());
                AkashicVoiceChatConfig.save();
                autoGainBtn.displayString = autoGainLabel();
                break;
            case BTN_ACTIVATION: {
                String cur = AkashicVoiceChatConfig.activationMode();
                String next = "ptt".equals(cur) ? "voice" : "voice".equals(cur) ? "always" : "ptt";
                AkashicVoiceChatConfig.setActivationMode(next);
                if ("voice".equals(next)) MicGate.setMode(MicGate.Mode.VOICE);
                else if ("always".equals(next)) MicGate.setMode(MicGate.Mode.ALWAYS);
                else MicGate.setMode(MicGate.Mode.PTT);
                AkashicVoiceChatConfig.save();
                activationBtn.displayString = activationLabel();
                break;
            }
            case BTN_TEST_MIC:
                micTesting = !micTesting;
                if (micTesting) startMonitor();
                else stopMonitor();
                testMicBtn.displayString = testMicLabel();
                break;
            case BTN_3D_AUDIO: {
                String next = "normal".equals(AkashicVoiceChatConfig.audio3dMode()) ? "off" : "normal";
                AkashicVoiceChatConfig.setAudio3dMode(next);
                AkashicVoiceChatConfig.save();
                audio3dBtn.displayString = audio3dLabel();
                break;
            }
            case BTN_SELECT_MIC:
                micTesting = false;
                stopMonitor();
                mc.displayGuiScreen(new GuiSelectMicrophone(this));
                return;
            case BTN_SELECT_SPEAKER:
                micTesting = false;
                stopMonitor();
                mc.displayGuiScreen(new GuiSelectSpeaker(this));
                return;
            case BTN_DONE:
                close();
                return;
            default:
                break;
        }
    }

    public void persistSliderValues() {
        if (volumeSlider != null && micAmpSlider != null
            && thresholdSlider != null
            && volumeSlider.getValue() == AkashicVoiceChatConfig.playbackVolume()
            && micAmpSlider.getValue() == AkashicVoiceChatConfig.micAmplification()
            && thresholdSlider.getValue() == AkashicVoiceChatConfig.thresholdDb()) return;
        if (volumeSlider != null) {
            AkashicVoiceChatConfig.setPlaybackVolume(volumeSlider.getValue());
        }
        if (micAmpSlider != null) {
            AkashicVoiceChatConfig.setMicAmplification(micAmpSlider.getValue());
        }
        if (thresholdSlider != null) {
            AkashicVoiceChatConfig.setThresholdDb(thresholdSlider.getValue());
        }
        AkashicVoiceChatConfig.save();
    }

    @Override
    public void mouseMovedOrUp(int x, int y, int evt) {
        super.mouseMovedOrUp(x, y, evt);
        if (evt == 0) {
            // Mouse-up. Persist current slider snapshots.
            persistSliderValues();
        }
    }

    private void startMonitor() {
        stopMonitor();
        // With loopback the player hears what the others would hear.
        monitor = new MicLevelMonitor(AkashicVoiceChatConfig.selectedMicDevice(), true);
        monitor.start();
    }

    private void stopMonitor() {
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == 1) close();
        else super.keyTyped(character, keyCode);
    }

    private void close() {
        persistSliderValues();
        stopMonitor();
        mc.displayGuiScreen(parent);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        stopMonitor();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        sheet(I18n.format("akashicvoicechat.gui.set.title"), Icon.SETTINGS, 374);

        showGain();
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (micTesting && monitor != null) drawDiagnosis();

        // Live level overlay drawn AFTER the buttons so it sits on top of the slider track.
        // Anchored just below the threshold slider for visibility.
        if (micTesting && monitor != null && thresholdSlider != null) {
            int barX = thresholdSlider.xPosition;
            int barY = thresholdSlider.yPosition + thresholdSlider.height + 1;
            int barW = thresholdSlider.width;
            int barH = 4;
            LevelMeterWidget bar = new LevelMeterWidget(barX, barY, barW, barH);
            bar.draw(monitor.latestRms());
        }
    }

    private void drawDiagnosis() {
        if (diagnosisLines == 0) return;
        MicVerdict verdict = monitor.verdict();
        String state = monitor.error() != null ? "failed" : verdict == null ? "listening" : verdict.key();
        int color = verdict == MicVerdict.GOOD ? 0xFF84EFB9
            : monitor.error() == null && (verdict == null || verdict == MicVerdict.WAITING) ? 0xFFC6DFDA : 0xFFFFC66D;
        String hint = monitor.howled() ? "howl" : "headset";
        int room = thresholdSlider.width;
        drawCenteredString(
            fontRendererObj,
            fontRendererObj.trimStringToWidth(I18n.format("akashicvoicechat.gui.micTest." + state), room),
            width / 2,
            diagnosisY,
            color);
        if (diagnosisLines == 1) return;
        drawCenteredString(
            fontRendererObj,
            fontRendererObj.trimStringToWidth(I18n.format("akashicvoicechat.gui.micTest." + hint), room),
            width / 2,
            diagnosisY + 10,
            monitor.howled() ? 0xFFFF7777 : 0xFFB2CDCB);
    }
}
