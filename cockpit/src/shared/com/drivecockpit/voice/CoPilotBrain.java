package com.drivecockpit.voice;

import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.data.OfflineNavStore;

import com.drivecockpit.data.NepaliDate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Offline complete-sentence NLU + conversational multi-turn Co-Pilot brain.
 * Understands full natural requests ("Open music and play When December Ends",
 * "Navigate from home to New Road", "How hot is the processor?"), keeps online
 * services opt-in ("... on YouTube"), and replies conversationally via Piper TTS.
 */
public class CoPilotBrain {
    public enum IntentType {
        NONE, SPEAK_ONLY,
        VOL_UP, VOL_DOWN, VOL_HIGH, VOL_MID, VOL_LOW, MUTE, UNMUTE, PAUSE, RESUME, NEXT, PREV,
        HOME, APPS, CAMERA, CLOSE_CAMERA, FAN_ON, FAN_OFF, NIGHT_MODE, DAY_MODE,
        WIFI_ON, WIFI_OFF, BT_ON, BT_OFF, DISPLAY_OFF, DISPLAY_ON, CLEAN_RAM,
        OPEN_MAPS, NAVIGATE_TO, SAVE_PLACE,
        OPEN_RADIO, OPEN_MUSIC, PLAY_LOCAL_MUSIC, PLAY_RANDOM_MUSIC,
        OPEN_VIDEO, PLAY_LOCAL_VIDEO, PLAY_RANDOM_VIDEO,
        OPEN_BT_AUDIO, OPEN_CARPLAY, OPEN_PHONE, OPEN_GALLERY, OPEN_FILES,
        OPEN_SOUND_EQ, OPEN_SETTINGS, OPEN_VEHICLE, OPEN_AUX,
        OPEN_YOUTUBE, PLAY_YOUTUBE, PLAY_SPOTIFY, OPEN_BROWSER, SEARCH_WEB, OPEN_PLAY_STORE,
        OPEN_APP_BY_NAME,
        OBD_ENABLE, OBD_DISABLE, OBD_DEMO, OBD_DTC_SCAN, OPEN_DIAGNOSTICS,
        CONVERSATIONAL_CHAT
    }

    public enum PendingState {
        NONE, CONFIRM_FAN_ON, CONFIRM_YOUTUBE_QUERY, ASK_SONG_NAME, CHAT_ACTIVE
    }

    public static class CommandStep {
        public final IntentType type;
        public final String payload;

        public CommandStep(IntentType type, String payload) {
            this.type = type;
            this.payload = payload != null ? payload : "";
        }
    }

    public static class BrainDecision {
        public final List<CommandStep> steps = new ArrayList<>();
        public String spokenReply = "";
        public String briefReply = "";
        public boolean keepListeningFollowup = false;
    }

    public static class CarContext {
        public float speedKmh;
        public float tripKm;
        public float odoKm;
        public float socTempC;
        public boolean fanOn;
        public boolean headLamp;
        public boolean hasGpsFix;
        public double lat;
        public double lon;
        public int satsUsed;
        public String nowPlayingTitle = "";
        public boolean audioPlaying;
        public int localAudioCount;
        public int localVideoCount;
        public boolean networkOnline;
        public boolean obdConnected;
        public int obdRpm = -1;
        public int obdCoolantC = -999;
        public float obdBatteryV = -1f;
        public int obdFuelPct = -1;
        public String obdGear = "--";
        public int obdDtcCount;
        public String obdHealthSummary = "";
        public String headingCardinal = "";
        public double altitudeM;
        public int smoothScore = 100;
    }

    private PendingState pendingState = PendingState.NONE;
    private String pendingPayload = "";
    private int jokeIdx = 0;

    private static final String[] JOKES = {
            "Why did the car never get lost? Because it always took the scenic route and trusted its co-pilot.",
            "Why don't traffic lights ever win an argument? Because they keep changing their mind every thirty seconds.",
            "What do you call a car that drives smoothly on mountain roads? A happy car with zero rattles."
    };

    private static final String[] TIPS = {
            "Keep a gentle steady throttle around sixty kilometers per hour on highways for best fuel economy.",
            "If you download your local city region inside Google Maps over Wi-Fi once, voice navigation works completely offline.",
            "You can say Hey Car, Next Song, or Mute anytime even while Maps or Video is open on screen."
    };

    public synchronized PendingState getPendingState() {
        return pendingState;
    }

    public synchronized void clearPending() {
        pendingState = PendingState.NONE;
        pendingPayload = "";
    }

    public synchronized BrainDecision process(String rawTranscript, CarContext ctx) {
        BrainDecision out = new BrainDecision();
        String s = normalizeSentence(rawTranscript);
        if (s.isEmpty()) return out;

        // 1. Handle active conversational follow-up / confirmations first
        if (pendingState != PendingState.NONE) {
            if (isNegative(s) || "cancel".equals(s) || "never mind".equals(s) || "no thanks".equals(s) || "stop talking".equals(s)) {
                pendingState = PendingState.NONE;
                pendingPayload = "";
                out.spokenReply = "Okay, cancelled.";
                out.briefReply = "Okay.";
                return out;
            }
            if (pendingState == PendingState.CONFIRM_FAN_ON && isAffirmative(s)) {
                pendingState = PendingState.NONE;
                out.steps.add(new CommandStep(IntentType.FAN_ON, ""));
                out.spokenReply = "Turning the cooling fan on now.";
                out.briefReply = "Fan on.";
                return out;
            }
            if (pendingState == PendingState.CONFIRM_YOUTUBE_QUERY && isAffirmative(s)) {
                String q = pendingPayload;
                pendingState = PendingState.NONE;
                pendingPayload = "";
                out.steps.add(new CommandStep(IntentType.PLAY_YOUTUBE, q));
                out.spokenReply = "Searching YouTube for " + q + ".";
                out.briefReply = "Opening YouTube.";
                return out;
            }
            if (pendingState == PendingState.ASK_SONG_NAME && !isGoodbye(s)) {
                pendingState = PendingState.NONE;
                out.steps.add(new CommandStep(IntentType.PLAY_LOCAL_MUSIC, s));
                return out;
            }
            if (pendingState == PendingState.CHAT_ACTIVE && isGoodbye(s)) {
                pendingState = PendingState.NONE;
                out.spokenReply = "Anytime! Just say Hey Car whenever you need me. Drive safe.";
                out.briefReply = "Drive safe.";
                return out;
            }
            // Clear pending if user moved on to a fresh command
            pendingState = PendingState.NONE;
            pendingPayload = "";
        }

        // 2. Compound music / video / youtube sentences:
        //    "open music and play When December Ends" / "open video and play EcoSport"
        String songQuery = matchOpenMusicAndPlay(s);
        if (songQuery != null) {
            if (songQuery.isEmpty()) {
                out.steps.add(new CommandStep(IntentType.OPEN_MUSIC, ""));
                out.spokenReply = "Opening Music.";
                out.briefReply = "Music.";
            } else {
                out.steps.add(new CommandStep(IntentType.PLAY_LOCAL_MUSIC, songQuery));
            }
            return out;
        }
        String vidQuery = matchOpenVideoAndPlay(s);
        if (vidQuery != null) {
            if (vidQuery.isEmpty()) {
                out.steps.add(new CommandStep(IntentType.OPEN_VIDEO, ""));
                out.spokenReply = "Opening Video player.";
                out.briefReply = "Video.";
            } else {
                out.steps.add(new CommandStep(IntentType.PLAY_LOCAL_VIDEO, vidQuery));
            }
            return out;
        }
        String ytCompound = matchYouTubeQuery(s);
        if (ytCompound != null) {
            if (ytCompound.isEmpty()) {
                out.steps.add(new CommandStep(IntentType.OPEN_YOUTUBE, ""));
                out.spokenReply = "Opening YouTube.";
                out.briefReply = "YouTube.";
            } else {
                out.steps.add(new CommandStep(IntentType.PLAY_YOUTUBE, ytCompound));
                out.spokenReply = "Searching YouTube for " + ytCompound + ".";
                out.briefReply = "YouTube " + ytCompound + ".";
            }
            return out;
        }
        String spCompound = matchSpotifyQuery(s);
        if (spCompound != null) {
            out.steps.add(new CommandStep(IntentType.PLAY_SPOTIFY, spCompound));
            out.spokenReply = spCompound.isEmpty() ? "Opening Spotify." : "Playing " + spCompound + " on Spotify.";
            out.briefReply = "Spotify.";
            return out;
        }

        // 3. Conversational live telemetry & Q&A
        BrainDecision qa = tryTelemetryOrChat(s, ctx);
        if (qa != null) return qa;

        // 4. Compound independent clauses joined by "and" / "and then" / "then"
        if (s.contains(" and then ") || s.contains(" then ") || s.contains(" and ")) {
            String[] parts = s.split(" (?:and then|then|and) ");
            if (parts.length == 2) {
                CommandStep s1 = parseSingleClause(parts[0].trim());
                CommandStep s2 = parseSingleClause(parts[1].trim());
                if (s1 != null && s2 != null && s1.type != IntentType.NONE && s2.type != IntentType.NONE) {
                    out.steps.add(s1);
                    out.steps.add(s2);
                    out.spokenReply = ackForStep(s1) + " and " + ackForStep(s2) + ".";
                    out.briefReply = "Done.";
                    return out;
                }
            }
        }

        // 5. Single sentence intent
        CommandStep single = parseSingleClause(s);
        if (single != null) {
            out.steps.add(single);
            if (single.type != IntentType.PLAY_LOCAL_MUSIC && single.type != IntentType.PLAY_LOCAL_VIDEO
                    && single.type != IntentType.NAVIGATE_TO && single.type != IntentType.SAVE_PLACE) {
                out.spokenReply = capitalizeFirst(ackForStep(single)) + ".";
                out.briefReply = ackShort(single);
            }
            return out;
        }

        // 6. Quiet miss fallback (HUD only — never nag loudly with error speech)
        out.spokenReply = "";
        out.briefReply = "Didn't catch that.";
        out.keepListeningFollowup = false;
        return out;
    }

    public synchronized void offerYoutubeFallback(String query, BrainDecision decision) {
        pendingState = PendingState.CONFIRM_YOUTUBE_QUERY;
        pendingPayload = query;
        decision.spokenReply = "I couldn't find " + query + " in your local music. Want me to search it on YouTube?";
        decision.briefReply = "Not found locally. Search YouTube?";
        decision.keepListeningFollowup = true;
    }

    private BrainDecision tryTelemetryOrChat(String s, CarContext ctx) {
        BrainDecision d = new BrainDecision();
        if (ctx == null) ctx = new CarContext();

        if (s.contains("what time") || s.contains("what is the time") || s.contains("what's the time")
                || s.contains("whats the time") || s.contains("tell me the time")
                || s.contains("tell me time") || "time".equals(s) || "the time".equals(s)
                || s.contains("current time")) {
            String t = new SimpleDateFormat("h:mm a", Locale.US).format(new Date());
            d.spokenReply = "It is " + t + ".";
            d.briefReply = t;
            return d;
        }
        if (s.contains("nepali date") || s.contains("bs date") || s.contains("bikram sambat")) {
            NepaliDate.BsDate bs = NepaliDate.fromCalendar(java.util.Calendar.getInstance());
            if (bs != null) {
                String txt = bs.formatUpper() + " BS";
                d.spokenReply = "Today in Bikram Sambat is " + bs.formatUpper() + ".";
                d.briefReply = txt;
                return d;
            }
        }
        if (s.contains("what date") || s.contains("what day") || s.contains("today")) {
            String dt = new SimpleDateFormat("EEEE, MMMM d", Locale.US).format(new Date());
            d.spokenReply = "Today is " + dt + ".";
            d.briefReply = dt;
            return d;
        }
        if (s.contains("how fast") || s.contains("my speed") || s.contains("current speed")) {
            int spd = Math.round(ctx.speedKmh);
            d.spokenReply = spd <= 1 ? "We are parked at zero kilometers per hour."
                    : "Current speed is " + spd + " kilometers per hour.";
            d.briefReply = spd + " km/h.";
            return d;
        }
        // OBD-II live vehicle diagnostics Q&A (our #1 commercial differentiator!)
        if (s.contains("car health") || s.contains("engine health") || s.contains("engine status")
                || s.contains("check engine") || s.contains("any error") || s.contains("any fault")
                || s.contains("diagnostics summary") || s.contains("vehicle health")) {
            d.spokenReply = (ctx.obdHealthSummary != null && !ctx.obdHealthSummary.isEmpty())
                    ? ctx.obdHealthSummary
                    : "OBD-II is not connected. Turn it on in Settings or say start OBD demo.";
            d.briefReply = ctx.obdConnected ? "Engine checked." : "OBD off.";
            return d;
        }
        if (s.contains("coolant") || s.contains("engine temp") || s.contains("engine heat") || s.contains("overheat")) {
            if (!ctx.obdConnected || ctx.obdCoolantC <= -100) {
                d.spokenReply = "Connect an OBD-II adapter to read coolant temperature.";
                d.briefReply = "OBD needed.";
            } else {
                String state = ctx.obdCoolantC >= 108 ? " Critical overheat!" : (ctx.obdCoolantC >= 103 ? " Running hot." : " Healthy.");
                d.spokenReply = "Engine coolant is " + ctx.obdCoolantC + " degrees Celsius." + state;
                d.briefReply = ctx.obdCoolantC + "°C";
            }
            return d;
        }
        if (s.contains("battery") || s.contains("voltage") || s.contains("alternator")) {
            if (!ctx.obdConnected || ctx.obdBatteryV <= 0f) {
                d.spokenReply = "Connect an OBD-II adapter to read battery voltage.";
                d.briefReply = "OBD needed.";
            } else {
                d.spokenReply = String.format(Locale.US, "Battery voltage is %.1f volts.", ctx.obdBatteryV);
                d.briefReply = String.format(Locale.US, "%.1fV", ctx.obdBatteryV);
            }
            return d;
        }
        if (s.contains("fuel") || s.contains("petrol") || s.contains("gas left") || s.contains("how much gas")) {
            if (!ctx.obdConnected || ctx.obdFuelPct < 0) {
                d.spokenReply = "Fuel level requires a connected OBD-II adapter that supports PID 012F.";
                d.briefReply = "Fuel N/A.";
            } else {
                d.spokenReply = "Fuel level is " + ctx.obdFuelPct + " percent.";
                d.briefReply = ctx.obdFuelPct + "% fuel";
            }
            return d;
        }
        if (s.contains("what rpm") || s.contains("my rpm") || s.contains("engine rpm")) {
            if (!ctx.obdConnected || ctx.obdRpm < 0) {
                d.spokenReply = "OBD-II is not connected to read RPM.";
                d.briefReply = "OBD needed.";
            } else {
                d.spokenReply = "Engine is at " + ctx.obdRpm + " RPM in gear " + (ctx.obdGear != null ? ctx.obdGear : "neutral") + ".";
                d.briefReply = ctx.obdRpm + " RPM";
            }
            return d;
        }
        if (s.contains("what gear") || s.contains("which gear")) {
            d.spokenReply = (!ctx.obdConnected || ctx.obdGear == null || "--".equals(ctx.obdGear))
                    ? "Connect OBD-II to estimate the current gear."
                    : "Estimated gear is " + ctx.obdGear + ".";
            d.briefReply = "Gear " + ctx.obdGear;
            return d;
        }
        if (s.contains("where am i") || s.contains("my location") || s.contains("heading") || s.contains("altitude")) {
            if (!ctx.hasGpsFix) {
                d.spokenReply = "Waiting for GPS lock.";
                d.briefReply = "No GPS fix.";
            } else {
                String dir = (ctx.headingCardinal != null && !ctx.headingCardinal.isEmpty()) ? ("heading " + ctx.headingCardinal + ", ") : "";
                d.spokenReply = String.format(Locale.US, "GPS locked, %saltitude %.0f meters, %d satellites.",
                        dir, ctx.altitudeM, ctx.satsUsed);
                d.briefReply = String.format(Locale.US, "%.0fm %s", ctx.altitudeM, ctx.headingCardinal);
            }
            return d;
        }
        if (s.contains("how far") || s.contains("trip distance") || s.contains("trip stats") || s.contains("odometer") || s.contains("trip summary")) {
            d.spokenReply = String.format(Locale.US,
                    "This trip is %.1f kilometers, smooth score %d, and lifetime odometer is %.1f kilometers.",
                    ctx.tripKm, ctx.smoothScore, ctx.odoKm);
            d.briefReply = String.format(Locale.US, "Trip %.1f km.", ctx.tripKm);
            return d;
        }
        if (s.contains("how hot") || s.contains("temperature") || s.contains("processor temp")
                || s.contains("cpu temp") || s.contains("system status") || s.contains("car status")
                || s.contains("how is the car")) {
            int temp = ctx.socTempC > 0 ? Math.round(ctx.socTempC) : 0;
            StringBuilder sb = new StringBuilder();
            if (temp > 0) sb.append("Processor temperature is ").append(temp).append(" degrees Celsius. ");
            sb.append("GPS has ").append(ctx.satsUsed).append(" satellites locked. ");
            sb.append("Cooling fan is ").append(ctx.fanOn ? "on." : "off.");
            if (!ctx.fanOn && temp >= 60) {
                sb.append(" Would you like me to turn the fan on?");
                pendingState = PendingState.CONFIRM_FAN_ON;
                d.keepListeningFollowup = true;
            }
            d.spokenReply = sb.toString();
            d.briefReply = temp > 0 ? temp + " degrees, fan " + (ctx.fanOn ? "on." : "off.") : "System good.";
            return d;
        }
        if (s.contains("what is playing") || s.contains("whats playing") || s.contains("which song")) {
            String title = ctx.nowPlayingTitle != null ? ctx.nowPlayingTitle.trim() : "";
            d.spokenReply = title.isEmpty() || title.contains("Paused")
                    ? "Nothing is playing right now. You have " + ctx.localAudioCount + " local songs ready."
                    : "Currently playing " + title + ".";
            d.briefReply = title.isEmpty() ? "Idle." : title;
            return d;
        }
        if (s.contains("how many songs") || s.contains("how many videos") || s.contains("local library")) {
            d.spokenReply = "I indexed " + ctx.localAudioCount + " local songs and "
                    + ctx.localVideoCount + " videos from your storage and USB drive.";
            d.briefReply = ctx.localAudioCount + " songs, " + ctx.localVideoCount + " videos.";
            return d;
        }
        if ("play a song".equals(s) || "play something".equals(s) || "i want to listen to a song".equals(s)) {
            d.spokenReply = "Sure, what song would you like me to play?";
            d.briefReply = "Which song?";
            d.keepListeningFollowup = true;
            pendingState = PendingState.ASK_SONG_NAME;
            return d;
        }

        // Conversational friendly chat (never force-reopen mic loop afterward)
        if ("hello".equals(s) || "hi".equals(s) || "hey".equals(s) || "good morning".equals(s)
                || "good afternoon".equals(s) || "good evening".equals(s)) {
            d.spokenReply = "Hello! " + VariantConfig.ASSISTANT_NAME + " ready.";
            d.briefReply = "Ready.";
            return d;
        }
        if (s.contains("how are you")) {
            d.spokenReply = "Running smooth and ready.";
            d.briefReply = "Running smooth.";
            return d;
        }
        if (s.contains("who are you") || s.contains("your name")) {
            d.spokenReply = "I am " + VariantConfig.ASSISTANT_NAME + ", your offline car assistant.";
            d.briefReply = VariantConfig.ASSISTANT_NAME;
            return d;
        }
        if (s.contains("what can you do") || s.equals("help")) {
            d.spokenReply = "Say play music, play FM, mute, unmute, full volume, open maps, or what is the time.";
            d.briefReply = "Music, FM, Maps, Volume.";
            return d;
        }
        if (s.contains("joke") || s.contains("make me laugh")) {
            d.spokenReply = JOKES[jokeIdx % JOKES.length];
            jokeIdx++;
            d.briefReply = "Joke.";
            return d;
        }
        if (s.contains("driving tip") || s.contains("advice") || s.contains("i am bored") || s.contains("im bored")) {
            d.spokenReply = TIPS[jokeIdx % TIPS.length];
            jokeIdx++;
            d.briefReply = "Tip.";
            return d;
        }
        if (s.contains("thank you") || "thanks".equals(s)) {
            d.spokenReply = "You're welcome! Keep your eyes on the road and enjoy the drive.";
            d.briefReply = "Anytime.";
            return d;
        }
        return null;
    }

    static CommandStep parseSingleClause(String s) {
        if (s == null || s.isEmpty()) return null;

        // Volume & media controls (check UNMUTE before MUTE; support full/high/low/medium volume cleanly)
        String sNoThe = s.replaceAll("\\bthe\\b", " ").replaceAll("\\s+", " ").trim();
        if (sNoThe.equals("unmute") || sNoThe.equals("un mute") || sNoThe.equals("unmute audio")
                || sNoThe.equals("unmute sound") || sNoThe.equals("on mute")
                || sNoThe.equals("but mute") || sNoThe.equals("and mute")
                || sNoThe.equals("mute off") || sNoThe.equals("sound on") || sNoThe.equals("volume on")) {
            return new CommandStep(IntentType.UNMUTE, "");
        }
        if (sNoThe.equals("mute") || sNoThe.equals("mute audio") || sNoThe.equals("mute sound")
                || sNoThe.equals("newt") || sNoThe.equals("silence") || sNoThe.equals("be quiet")) {
            return new CommandStep(IntentType.MUTE, "");
        }
        if (sNoThe.equals("full volume") || sNoThe.equals("high volume") || sNoThe.equals("max volume")
                || sNoThe.equals("maximum volume") || sNoThe.equals("loud volume") || sNoThe.equals("volume full")
                || sNoThe.equals("volume max")) {
            return new CommandStep(IntentType.VOL_HIGH, "");
        }
        if (sNoThe.equals("low volume") || sNoThe.equals("minimum volume") || sNoThe.equals("min volume")
                || sNoThe.equals("soft volume") || sNoThe.equals("quiet volume") || sNoThe.equals("volume low")) {
            return new CommandStep(IntentType.VOL_LOW, "");
        }
        if (sNoThe.equals("medium volume") || sNoThe.equals("half volume") || sNoThe.equals("normal volume")) {
            return new CommandStep(IntentType.VOL_MID, "");
        }
        if (sNoThe.equals("volume up") || sNoThe.equals("louder") || sNoThe.equals("sound up")
                || sNoThe.equals("volume high") || sNoThe.contains("increase volume")
                || sNoThe.contains("increase sound") || sNoThe.contains("turn up volume")
                || sNoThe.contains("turn volume up") || sNoThe.contains("raise volume")
                || sNoThe.contains("make it louder") || sNoThe.contains("volume higher")
                || sNoThe.contains("awaj badau") || sNoThe.contains("volume badau") || sNoThe.contains("ali thulo")) {
            return new CommandStep(IntentType.VOL_UP, "");
        }
        if (sNoThe.equals("volume down") || sNoThe.equals("quieter") || sNoThe.equals("sound down")
                || sNoThe.contains("decrease volume")
                || sNoThe.contains("reduce volume") || sNoThe.contains("decrease sound")
                || sNoThe.contains("turn down volume") || sNoThe.contains("turn volume down")
                || sNoThe.contains("volume lower") || sNoThe.contains("lower volume")
                || sNoThe.contains("lower sound") || sNoThe.contains("make it quieter")
                || sNoThe.contains("awaj kam") || sNoThe.contains("volume kam") || sNoThe.contains("ali sano")) {
            return new CommandStep(IntentType.VOL_DOWN, "");
        }
        if (s.equals("next") || s.equals("next song") || s.equals("next track") || s.equals("skip")
                || s.equals("skip song") || s.equals("change song") || s.equals("arko bajau") || s.equals("aru bajau")) {
            return new CommandStep(IntentType.NEXT, "");
        }
        if (s.equals("previous") || s.equals("previous song") || s.equals("previous track")
                || s.equals("last song") || s.equals("go back song")) {
            return new CommandStep(IntentType.PREV, "");
        }
        if (s.equals("stop") || s.equals("pause") || s.equals("pause music") || s.equals("pause song")
                || s.equals("stop music") || s.equals("stop song") || s.equals("banda gara")) {
            return new CommandStep(IntentType.PAUSE, "");
        }
        if (s.equals("resume") || s.equals("resume music") || s.equals("continue music") || s.equals("play")) {
            return new CommandStep(IntentType.RESUME, "");
        }

        // Home, apps & cabin hardware
        if (s.equals("home") || s.equals("go home") || s.equals("home screen") || s.equals("back home") || s.equals("go back home")) {
            return new CommandStep(IntentType.HOME, "");
        }
        if (s.equals("apps") || s.equals("open apps") || s.equals("all apps") || s.equals("show apps")) {
            return new CommandStep(IntentType.APPS, "");
        }
        if (s.equals("close camera") || s.equals("hide camera")) return new CommandStep(IntentType.CLOSE_CAMERA, "");
        if (s.equals("camera") || s.equals("open camera") || s.equals("rear camera")) return new CommandStep(IntentType.CAMERA, "");
        if (s.contains("fan on") || s.contains("cooling on")) return new CommandStep(IntentType.FAN_ON, "");
        if (s.contains("fan off") || s.contains("cooling off")) return new CommandStep(IntentType.FAN_OFF, "");
        if (s.contains("night mode") || s.contains("dim screen") || s.contains("dim the screen")) return new CommandStep(IntentType.NIGHT_MODE, "");
        if (s.contains("day mode") || s.contains("bright screen") || s.contains("brighten screen")) return new CommandStep(IntentType.DAY_MODE, "");

        // Wi-Fi, Bluetooth & Display Power toggles
        if (sNoThe.equals("wifi on") || sNoThe.equals("turn on wifi") || sNoThe.equals("turn wifi on") || sNoThe.equals("enable wifi")) {
            return new CommandStep(IntentType.WIFI_ON, "");
        }
        if (sNoThe.equals("wifi off") || sNoThe.equals("turn off wifi") || sNoThe.equals("turn wifi off") || sNoThe.equals("disable wifi")) {
            return new CommandStep(IntentType.WIFI_OFF, "");
        }
        if (sNoThe.equals("bluetooth on") || sNoThe.equals("turn on bluetooth") || sNoThe.equals("turn bluetooth on") || sNoThe.equals("enable bluetooth")) {
            return new CommandStep(IntentType.BT_ON, "");
        }
        if (sNoThe.equals("bluetooth off") || sNoThe.equals("turn off bluetooth") || sNoThe.equals("turn bluetooth off") || sNoThe.equals("disable bluetooth")) {
            return new CommandStep(IntentType.BT_OFF, "");
        }
        if (sNoThe.equals("screen off") || sNoThe.equals("display off") || sNoThe.equals("turn off display") || sNoThe.equals("turn display off")
                || sNoThe.equals("turn off screen") || sNoThe.equals("turn screen off") || sNoThe.equals("blackout") || sNoThe.equals("sleep display")) {
            return new CommandStep(IntentType.DISPLAY_OFF, "");
        }
        if (sNoThe.equals("screen on") || sNoThe.equals("display on") || sNoThe.equals("turn on display") || sNoThe.equals("turn display on")
                || sNoThe.equals("turn on screen") || sNoThe.equals("turn screen on") || sNoThe.equals("wake screen") || sNoThe.equals("wake display")) {
            return new CommandStep(IntentType.DISPLAY_ON, "");
        }
        if (s.equals("free memory") || s.equals("clear memory") || s.equals("clean ram")
                || s.equals("free up memory") || s.equals("free up ram")
                || s.equals("boost memory") || s.equals("clear background apps")) {
            return new CommandStep(IntentType.CLEAN_RAM, "");
        }

        // Save GPS place offline: "save this place as home", "save current location as office"
        if (s.startsWith("save this place as ") || s.startsWith("save this location as ")
                || s.startsWith("save current location as ") || s.startsWith("remember this place as ")) {
            String name = s.replaceFirst("^(save this place as |save this location as |save current location as |remember this place as )", "").trim();
            if (!name.isEmpty()) return new CommandStep(IntentType.SAVE_PLACE, name);
        }

        // Offline & online navigation
        if (s.startsWith("navigate ") || s.startsWith("directions ") || s.startsWith("take me ")
                || s.startsWith("drive to ") || s.startsWith("route to ") || s.startsWith("go to ")) {
            String rawDest = s.replaceFirst("^(navigate to |navigate |directions to |directions |take me to |take me |drive to |route to |go to )", "").trim();
            String dest = OfflineNavStore.extractDestination(rawDest);
            if ("home".equals(dest)) return new CommandStep(IntentType.NAVIGATE_TO, "home");
            return dest.isEmpty() ? new CommandStep(IntentType.OPEN_MAPS, "") : new CommandStep(IntentType.NAVIGATE_TO, dest);
        }

        // Fixed app triggers
        if (s.equals("maps") || s.equals("open maps") || s.equals("open map") || s.equals("navigation")) {
            return new CommandStep(IntentType.OPEN_MAPS, "");
        }
        if (sNoThe.equals("fm") || sNoThe.equals("play fm") || sNoThe.equals("open fm") || sNoThe.equals("fm radio")
                || sNoThe.equals("play fm radio") || sNoThe.equals("open fm radio") || sNoThe.equals("start fm")
                || sNoThe.equals("radio") || sNoThe.equals("play radio") || sNoThe.equals("open radio")
                || sNoThe.equals("do radio") || sNoThe.equals("start radio") || sNoThe.equals("put on radio")
                || sNoThe.equals("put on fm") || sNoThe.equals("put on fm radio")) {
            return new CommandStep(IntentType.OPEN_RADIO, "");
        }
        if ("shuffle".equals(s) || "shuffle music".equals(s) || "shuffle songs".equals(s)
                || "play random".equals(s) || "play random song".equals(s)
                || "play something".equals(s) || "play a song".equals(s)
                || "geet bajau".equals(s) || "gana bajau".equals(s)) {
            return new CommandStep(IntentType.PLAY_RANDOM_MUSIC, "");
        }
        if ("play random video".equals(s) || "shuffle video".equals(s) || "shuffle videos".equals(s)) {
            return new CommandStep(IntentType.PLAY_RANDOM_VIDEO, "");
        }
        if (s.equals("music") || s.equals("play music") || s.equals("open music")
                || s.equals("local music") || s.equals("music player")) {
            return new CommandStep(IntentType.OPEN_MUSIC, "");
        }
        if (s.equals("video") || s.equals("videos") || s.equals("open video") || s.equals("play video") || s.equals("open videos")) {
            return new CommandStep(IntentType.OPEN_VIDEO, "");
        }
        if (s.equals("bluetooth") || s.equals("bluetooth music") || s.equals("bluetooth audio")
                || s.equals("open bluetooth") || s.equals("play bluetooth")) {
            return new CommandStep(IntentType.OPEN_BT_AUDIO, "");
        }
        if (s.equals("carplay") || s.equals("open carplay") || s.equals("android auto") || s.equals("open android auto")) {
            return new CommandStep(IntentType.OPEN_CARPLAY, "");
        }
        if (s.equals("phone") || s.equals("open phone") || s.equals("call phone") || s.equals("contacts")) {
            return new CommandStep(IntentType.OPEN_PHONE, "");
        }
        if (s.equals("gallery") || s.equals("open gallery") || s.equals("photos") || s.equals("open photos")) {
            return new CommandStep(IntentType.OPEN_GALLERY, "");
        }
        if (s.equals("files") || s.equals("open files") || s.equals("file manager")) {
            return new CommandStep(IntentType.OPEN_FILES, "");
        }
        if (s.equals("sound") || s.equals("equalizer") || s.equals("sound equalizer") || s.equals("open sound")) {
            return new CommandStep(IntentType.OPEN_SOUND_EQ, "");
        }
        if (s.equals("settings") || s.equals("open settings") || s.equals("car setup")) {
            return new CommandStep(IntentType.OPEN_SETTINGS, "");
        }
        if (s.equals("vehicle") || s.equals("open vehicle")) return new CommandStep(IntentType.OPEN_VEHICLE, "");
        if (s.equals("aux") || s.equals("open aux")) return new CommandStep(IntentType.OPEN_AUX, "");
        if (s.equals("youtube") || s.equals("open youtube")) return new CommandStep(IntentType.OPEN_YOUTUBE, "");
        if (s.equals("browser") || s.equals("open browser") || s.equals("chrome") || s.equals("open chrome")) {
            return new CommandStep(IntentType.OPEN_BROWSER, "");
        }
        if (s.equals("play store") || s.equals("open play store")) return new CommandStep(IntentType.OPEN_PLAY_STORE, "");

        // OBD-II & Live Diagnostics voice controls
        if (s.matches("^(?:enable|turn on|start|connect)(?: the)? obd(?:2|ii)?$") || s.equals("obd on")) {
            return new CommandStep(IntentType.OBD_ENABLE, "");
        }
        if (s.matches("^(?:disable|turn off|stop|disconnect)(?: the)? obd(?:2|ii)?$") || s.equals("obd off")) {
            return new CommandStep(IntentType.OBD_DISABLE, "");
        }
        if (s.contains("obd demo") || s.contains("demo telemetry") || s.contains("simulate obd") || s.contains("demo mode")) {
            return new CommandStep(IntentType.OBD_DEMO, "");
        }
        if (s.contains("scan fault") || s.contains("scan dtc") || s.contains("read fault") || s.contains("check fault") || s.contains("scan error")) {
            return new CommandStep(IntentType.OBD_DTC_SCAN, "");
        }
        if (s.contains("diagnostics") || s.contains("telemetry") || s.contains("engine stats") || s.contains("pro drive") || s.contains("gauges")) {
            return new CommandStep(IntentType.OPEN_DIAGNOSTICS, "");
        }

        // Web search
        if (s.startsWith("search ") || s.startsWith("google ")) {
            String q = s.replaceFirst("^(search |google )", "").trim();
            return q.isEmpty() ? new CommandStep(IntentType.OPEN_BROWSER, "") : new CommandStep(IntentType.SEARCH_WEB, q);
        }

        // Open any installed app ("open brave", "open spotify", "open vlc")
        if (s.startsWith("open ") || s.startsWith("launch ") || s.startsWith("start ")) {
            String app = s.replaceFirst("^(open |launch |start )", "")
                    .replaceFirst("^the ", "").replaceFirst(" app$", "").trim();
            if (!app.isEmpty()) return new CommandStep(IntentType.OPEN_APP_BY_NAME, app);
        }

        // Offline local video request: "play <title> video" / "watch local video <title>"
        if ((s.startsWith("play ") || s.startsWith("watch ")) && (s.endsWith(" video") || s.startsWith("play video ") || s.startsWith("watch video "))) {
            String v = s.replaceFirst("^(play video |watch video |play |watch )", "")
                    .replaceFirst(" video$", "").trim();
            return v.isEmpty() ? new CommandStep(IntentType.OPEN_VIDEO, "") : new CommandStep(IntentType.PLAY_LOCAL_VIDEO, v);
        }

        // Offline local song request: "play <song name or category>" (NEVER redirects to YouTube automatically!)
        if (s.startsWith("play ") || s.startsWith("put on ")) {
            String q = s.replaceFirst("^(play |put on )", "")
                    .replaceFirst("^(?:some |any |me |the song |a song |song )", "").trim();
            if (q.isEmpty()) return new CommandStep(IntentType.RESUME, "");
            return new CommandStep(IntentType.PLAY_LOCAL_MUSIC, q);
        }

        return null;
    }

    private static String matchOpenMusicAndPlay(String s) {
        if (s.matches("^open (?:the )?music(?: player)? and play(?: the song)? (.+)$")) {
            return s.replaceFirst("^open (?:the )?music(?: player)? and play(?: the song)? ", "").trim();
        }
        if (s.matches("^play (.+) in (?:the )?music(?: player)?$")) {
            return s.replaceFirst("^play ", "").replaceFirst(" in (?:the )?music(?: player)?$", "").trim();
        }
        return null;
    }

    private static String matchOpenVideoAndPlay(String s) {
        if (s.matches("^open (?:the )?video(?: player)? and play (.+)$")) {
            return s.replaceFirst("^open (?:the )?video(?: player)? and play ", "").trim();
        }
        if (s.matches("^play (.+) in (?:the )?video(?: player)?$")) {
            return s.replaceFirst("^play ", "").replaceFirst(" in (?:the )?video(?: player)?$", "").trim();
        }
        return null;
    }

    private static String matchYouTubeQuery(String s) {
        if (s.matches("^(?:open )?youtube and (?:play|watch|search|find)(?: for)? (.+)$")) {
            return s.replaceFirst("^(?:open )?youtube and (?:play|watch|search|find)(?: for)? ", "").trim();
        }
        if (s.matches("^(?:open youtube )?(?:search|find) youtube(?: for)? (.+)$")) {
            return s.replaceFirst("^(?:open youtube )?(?:search|find) youtube(?: for)? ", "").trim();
        }
        if (s.matches("^open youtube search(?: for)? (.+)$")) {
            return s.replaceFirst("^open youtube search(?: for)? ", "").trim();
        }
        if (s.contains("on youtube") || s.contains("in youtube")) {
            return s.replaceAll("\\b(on|in) youtube\\b", "")
                    .replaceFirst("^(?:play|watch|search|find|open)(?: for)? ", "").trim();
        }
        if (s.startsWith("youtube search ")) {
            return s.substring(15).replaceFirst("^for ", "").trim();
        }
        if (s.startsWith("youtube ")) {
            return s.substring(8).trim();
        }
        return null;
    }

    private static String matchSpotifyQuery(String s) {
        if (s.matches("^open spotify and play (.+)$")) {
            return s.replaceFirst("^open spotify and play ", "").trim();
        }
        if (s.contains("on spotify") || s.contains("in spotify")) {
            return s.replaceAll("\\b(on|in) spotify\\b", "").replaceFirst("^(play|open) ", "").trim();
        }
        return null;
    }

    static String normalizeSentence(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT)
                .replace("wi-fi", "wifi")
                .replace("wi fi", "wifi")
                .replace("blue tooth", "bluetooth")
                .replace("un mute", "unmute")
                .replace("you tube", "youtube")
                .replace("u tube", "youtube")
                .replace("cool ant", "coolant")
                .replace("volt age", "voltage")
                .replace("bat try", "battery")
                .replace("ob d", "obd")
                .replace("o b d", "obd")
                .replace("d t c", "dtc")
                .replace("eng in", "engine")
                .replace("check engin", "check engine")
                .replace("fault cod", "fault code")
                .replace("error cod", "error code")
                .replace("nepalese", "nepali")
                .replaceAll("\\bf m\\b", "fm")
                .replaceAll("[^a-z0-9' ]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        // Strip leading wake phrases BEFORE collapsing "car play" -> "carplay", so "hey car play ..." never becomes "hey carplay ..."
        s = s.replaceFirst("^(?:hey car|hey ford|hey ecosport|okay car|okay ford|jarvis|hey|hi)\\s+", "");
        if (!s.startsWith("car play") && !s.startsWith("carplay") && !s.startsWith("car status") && !s.startsWith("car setup")) {
            s = s.replaceFirst("^(?:car|ford)\\s+", "");
        }
        s = s.replace("car play", "carplay");
        s = s.replaceFirst("^(?:please|can you please|can you|could you please|could you|would you|will you|do you)\\s+", "");
        s = s.replaceFirst("^(?:i want to|i want you to|i would like to|id like to|just|let me|try to)\\s+", "");
        s = s.replaceAll("\\s+(?:please|right now|for me)$", "").trim();
        return s;
    }

    private static boolean isAffirmative(String s) {
        return s.equals("yes") || s.equals("yeah") || s.equals("yep") || s.equals("sure")
                || s.equals("ok") || s.equals("okay") || s.equals("do it") || s.equals("please do")
                || s.equals("turn it on") || s.equals("go ahead");
    }

    private static boolean isNegative(String s) {
        return s.equals("no") || s.equals("nope") || s.equals("nah") || s.equals("dont") || s.equals("don't");
    }

    private static boolean isGoodbye(String s) {
        return s.equals("bye") || s.equals("goodbye") || s.equals("thanks bye")
                || s.equals("nothing else") || s.equals("thats all") || s.equals("that's all");
    }

    private static String ackForStep(CommandStep st) {
        switch (st.type) {
            case VOL_UP: return "turning volume up";
            case VOL_DOWN: return "lowering volume";
            case VOL_HIGH: return "setting volume high";
            case VOL_MID: return "setting volume medium";
            case VOL_LOW: return "setting volume low";
            case MUTE: return "muting audio";
            case UNMUTE: return "unmuting audio";
            case NEXT: return "playing next track";
            case PREV: return "playing previous track";
            case PAUSE: return "pausing";
            case RESUME: return "resuming playback";
            case HOME: return "going home";
            case APPS: return "opening apps";
            case CAMERA: return "opening camera";
            case CLOSE_CAMERA: return "closing camera";
            case FAN_ON: return "turning cooling fan on";
            case FAN_OFF: return "turning cooling fan off";
            case NIGHT_MODE: return "dimming screen";
            case DAY_MODE: return "brightening screen";
            case WIFI_ON: return "turning Wi-Fi on";
            case WIFI_OFF: return "turning Wi-Fi off";
            case BT_ON: return "turning Bluetooth on";
            case BT_OFF: return "turning Bluetooth off";
            case DISPLAY_OFF: return "turning display off";
            case DISPLAY_ON: return "waking display";
            case CLEAN_RAM: return "clearing background memory";
            case OPEN_MAPS: return "opening Maps";
            case OPEN_RADIO: return "opening FM radio";
            case OPEN_MUSIC: return "opening Music";
            case OPEN_VIDEO: return "opening Video player";
            case OPEN_BT_AUDIO: return "opening Bluetooth audio";
            case OPEN_CARPLAY: return "opening CarPlay";
            case OPEN_PHONE: return "opening Phone";
            case OPEN_GALLERY: return "opening Gallery";
            case OPEN_FILES: return "opening Files";
            case OPEN_SOUND_EQ: return "opening Sound Equalizer";
            case OPEN_SETTINGS: return "opening Settings";
            case OPEN_VEHICLE: return "opening Vehicle tools";
            case OPEN_AUX: return "opening AUX";
            case OPEN_YOUTUBE: return "opening YouTube";
            case OPEN_BROWSER: return "opening Browser";
            case OPEN_PLAY_STORE: return "opening Play Store";
            case OPEN_APP_BY_NAME: return "opening " + st.payload;
            case SEARCH_WEB: return "searching for " + st.payload;
            default: return "done";
        }
    }

    private static String ackShort(CommandStep st) {
        switch (st.type) {
            case VOL_UP: return "Vol +";
            case VOL_DOWN: return "Vol -";
            case VOL_HIGH: return "High Vol";
            case VOL_MID: return "Mid Vol";
            case VOL_LOW: return "Low Vol";
            case MUTE: return "Muted";
            case UNMUTE: return "Sound On";
            case NEXT: return "Next";
            case PREV: return "Previous";
            case PAUSE: return "Paused";
            case RESUME: return "Playing";
            case HOME: return "Home";
            case WIFI_ON: return "Wi-Fi On";
            case WIFI_OFF: return "Wi-Fi Off";
            case BT_ON: return "BT On";
            case BT_OFF: return "BT Off";
            case DISPLAY_OFF: return "Screen Off";
            case DISPLAY_ON: return "Screen On";
            case CLEAN_RAM: return "Boosted";
            default: return "Done";
        }
    }

    private static String capitalizeFirst(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
