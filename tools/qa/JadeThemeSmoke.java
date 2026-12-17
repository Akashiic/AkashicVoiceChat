package dev.akashic.voicechat.client.gui;

import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Constructor;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import javax.imageio.ImageIO;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.Locale;

import cpw.mods.fml.relauncher.FMLInjectionData;
import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.playback.AudioPlayback;
import dev.akashic.voicechat.client.playback.SpeakerControls;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/** Run on the Forge development classpath. No world, audio device or GL context is created. */
public final class JadeThemeSmoke {

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void inject(Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    private static class Settings extends GuiVoiceChatSettings {
        List<GuiButton> buttons() { return buttonList; }
        void toggle() {
            for (GuiButton b : buttonList) {
                if (b.displayString.startsWith("akashicvoicechat.gui.set.theme")) {
                    actionPerformed(b);
                    return;
                }
            }
            throw new AssertionError("missing theme switch");
        }
    }

    private static class Hub extends GuiVoiceChatHub {
        List<GuiButton> buttons() {
            return buttonList;
        }
    }

    private static void checkButtons(List<GuiButton> buttons, int w, int h) {
        for (GuiButton a : buttons) {
            check(a.xPosition >= 0 && a.yPosition >= 0 && a.xPosition + a.width <= w
                && a.yPosition + a.height <= h, "off screen: " + a.id);
            for (GuiButton b : buttons) {
                if (a == b) continue;
                check(a.id != b.id, "duplicate button ID");
                check(a.xPosition + a.width <= b.xPosition || b.xPosition + b.width <= a.xPosition
                    || a.yPosition + a.height <= b.yPosition || b.yPosition + b.height <= a.yPosition,
                    "overlap: " + a.id + " and " + b.id);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void layout() throws Exception {
        Field buttons = net.minecraft.client.gui.GuiScreen.class.getDeclaredField("buttonList");
        buttons.setAccessible(true);
        for (int w : new int[] {300, 320, 376, 427, 480, 854}) {
            for (int h : new int[] {220, 240, 270, 300, 480}) {
                JadeLayout l = new JadeLayout(w, h);
                check(l.percent(l.thumb(100, 300), 300) == 100, "unity gain");
                check(l.trackEnd - l.track >= 44, "short slider");
                check(l.percent(l.track - 50, 100) == 0 && l.percent(l.trackEnd + 50, 300) == 300, "clamp");
                for (int i = 0; i <= JadeLayout.ROWS; i++) {
                    check(l.hitSlider(l.track, l.rowY(i)) == i, "slider hit");
                    check(l.hitSlider(l.trackEnd + 1, l.rowY(i)) < 0, "hit outside track");
                }
                Hub hub = new Hub();
                hub.width = w;
                hub.height = h;
                hub.initGui();
                checkButtons(hub.buttons(), w, h);
                Settings settings = new Settings();
                settings.width = w;
                settings.height = h;
                settings.initGui();
                checkButtons(settings.buttons(), w, h);
                for (JadeScreen menu : new JadeScreen[] {new GuiVoiceQuality(hub), new GuiTouchTalk(hub),
                        new GuiSelectSpeaker(settings), new GuiGroupInviteBanner(null)}) {
                    menu.width = w;
                    menu.height = h;
                    menu.initGui();
                    List<GuiButton> controls = (List<GuiButton>) buttons.get(menu);
                    checkButtons(controls, w, h);
                    for (GuiButton control : controls) {
                        check(control instanceof dev.akashic.voicechat.client.gui.widget.IconButton, "legacy button");
                        check(control.yPosition >= menu.top() + 29
                            && control.yPosition + control.height <= menu.bottom() - 9, "outside panel");
                    }
                }
            }
        }
    }

    private static void testSliders() throws Exception {
        Constructor<AudioPlayback> constructor = AudioPlayback.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        AudioPlayback first = constructor.newInstance();
        AudioPlayback replacement = constructor.newInstance();
        UUID id = new UUID(0, 37);
        first.speakerControls().update(id, 80, true);
        replacement.speakerControls().update(id, 80, false);
        inject(AudioPlayback.class, "instance", first);
        Hub hub = new Hub();
        hub.width = 320;
        hub.height = 240;
        JadeLayout l = new JadeLayout(hub.width, hub.height);
        hub.initGui();
        hub.mouseClicked(l.track, l.rowY(0), 0);
        SpeakerControls.State muted = first.speakerControls().state(id);
        check(muted.muted() && muted.percent() == 0, "drag preserves mute");
        hub.mouseClickMove(l.trackEnd + 10, l.rowY(1), 0, 1L);
        check(first.speakerControls().state(id).percent() == 100, "drag clamps");
        inject(AudioPlayback.class, "instance", replacement);
        hub.mouseClickMove(l.track, l.rowY(0), 0, 2L);
        check(replacement.speakerControls().state(id).percent() == 80, "drag cannot cross sessions");
        hub.mouseMovedOrUp(l.track, l.rowY(0), 0);
        hub.mouseClicked(l.trackEnd, l.masterY, 0);
        hub.onGuiClosed();
        check(AkashicVoiceChatConfig.playbackVolume() == 3.0, "master gain");
        inject(AudioPlayback.class, "instance", null);
    }

    private static void atlas(String theme, int size) throws Exception {
        String path = "/assets/akashicvoicechat/textures/gui/" + theme + ".png";
        BufferedImage image = ImageIO.read(JadeThemeSmoke.class.getResource(path));
        check(image.getWidth() == size && image.getHeight() == size, theme);
        check(Icon.values().length == 16, "atlas coverage");
        for (Icon icon : Icon.values()) {
            int visible = 0, red = 0;
            for (int x = 0; x < size/4; x++) for (int y = 0; y < size/4; y++) {
                int argb = image.getRGB(size/4 * (icon.ordinal() % 4) + x, size/4 * (icon.ordinal() / 4) + y);
                if ((argb >>> 24) < 128) continue;
                visible++;
                if (((argb >> 16) & 255) > ((argb >> 8) & 255) + 50) red++;
            }
            check(visible > 40 && visible < size*size/16, "bad sprite: " + icon);
            check((red > 10) == (icon.name().endsWith("_OFF") || icon == Icon.OFFLINE), "state: " + icon);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("jade-qa").toFile();
        File cfg = new File(dir, "test.cfg");
        dir.deleteOnExit();
        cfg.deleteOnExit();
        inject(FMLInjectionData.class, "minecraftHome", dir);
        inject(I18n.class, "i18nLocale", new Locale());
        AkashicVoiceChatConfig.load(cfg);
        check(!AkashicVoiceChatConfig.useGeloIcons(), "default");
        Settings settings = new Settings();
        settings.width = 320;
        settings.height = 240;
        settings.initGui();
        MicGate.setMuted(true);
        settings.toggle();
        check(AkashicVoiceChatConfig.useGeloIcons() && MicGate.isMuted(), "live theme");
        AkashicVoiceChatConfig.load(cfg);
        check(AkashicVoiceChatConfig.useGeloIcons(), "reload Gelo");
        settings.toggle();
        AkashicVoiceChatConfig.load(cfg);
        check(!AkashicVoiceChatConfig.useGeloIcons(), "reload Brisa");
        String data = new String(Files.readAllBytes(cfg.toPath()), StandardCharsets.UTF_8);
        check(data.contains("iconTheme=brisa"), "theme key");
        Files.write(cfg.toPath(), data.replace("iconTheme=brisa", "iconTheme=unknown").getBytes(StandardCharsets.UTF_8));
        AkashicVoiceChatConfig.load(cfg);
        check(!AkashicVoiceChatConfig.useGeloIcons(), "fallback");
        check(JadeScreen.fade(-1) == 0F && JadeScreen.fade(0) == 0F, "transparent start");
        check(JadeScreen.fade(90_000_000L) == 0.5F, "blur midpoint");
        check(JadeScreen.fade(180_000_000L) == 1F && JadeScreen.fade(Long.MAX_VALUE) == 1F, "blur end");
        layout();
        testSliders();
        AkashicVoiceChatConfig.load(cfg);
        check(AkashicVoiceChatConfig.playbackVolume() == 3.0, "master gain persists on close");
        for(String name : new String[]{"brisa","gelo"}) {
            atlas(name,512);
            atlas(name+"_256",256);
            atlas(name+"_128",128);
        }
        check(!GuiInvitePlayers.visibleHit(154,166,22) && !GuiInvitePlayers.visibleHit(20,166,22)
            && GuiInvitePlayers.visibleHit(151,166,22), "invite hit limits");
        check(dev.akashic.voicechat.client.keybinds.AkashicVoiceChatKeybinds.PTT.getKeyCode()
            == org.lwjgl.input.Keyboard.KEY_X, "default PTT");
        System.out.println("JADE_OK themes=2 sprites=32 resolutions=3 layouts=30");
    }
}
