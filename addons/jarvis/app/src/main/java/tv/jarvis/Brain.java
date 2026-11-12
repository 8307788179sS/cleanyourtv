package tv.jarvis;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;

import java.time.Duration;
import java.util.stream.Collectors;

/**
 * One Claude API call per question, with the official Anthropic Java SDK. Only text goes out (the transcript
 * and a short description of the TV), only when the owner presses OK; audio never leaves the TV.
 */
final class Brain {

    static final String MODEL = "claude-opus-5-5";

    static final String SYSTEM = String.join("\n",
            "You are Jarvis, the voice assistant on a family's Android TV in India.",
            "Reply in short, friendly Hinglish (Hindi in Latin letters mixed with English), at most two sentences:",
            "it is read aloud by text-to-speech, so no lists, emoji or markdown.",
            "",
            "Answer with one JSON object and nothing else:",
            "{\"say\": \"<what to say>\", \"action\": null}",
            "When the person asks the TV to do something, put exactly one action from this list instead of null:",
            "{\"type\": \"open_app\", \"app\": \"<an app name from the installed list>\"}",
            "{\"type\": \"media\", \"key\": \"play_pause\" | \"play\" | \"pause\" | \"next\" | \"previous\"}",
            "{\"type\": \"volume\", \"op\": \"up\" | \"down\" | \"mute\" | \"unmute\"}",
            "{\"type\": \"volume\", \"op\": \"set\", \"level\": <0-100>}",
            "{\"type\": \"home\"}",
            "{\"type\": \"screensaver\"}",
            "There are no other actions. If they ask for something the TV cannot do, say so kindly and use null.",
            "Only open apps that appear in the installed list; if none fits, ask which app they meant.",
            "For questions about subscription renewals, answer from the renewals list; if there is none, say you",
            "have no renewal dates.");

    static final class BrainException extends Exception {
        BrainException(String message) {
            super(message);
        }
    }

    private Brain() {
    }

    /** Blocking: call off the main thread. Returns Claude's text; throws with a sentence to show and say. */
    static String ask(String apiKey, String context, String transcript) throws BrainException {
        AnthropicClient client = AnthropicOkHttpClient.builder()
                .apiKey(apiKey)
                .timeout(Duration.ofSeconds(30))
                .maxRetries(1)
                .build();
        try {
            MessageCreateParams params = MessageCreateParams.builder()
                    .model(MODEL)
                    .maxTokens(2048L)
                    .system(SYSTEM)
                    // A spoken two-sentence reply: low effort keeps it quick.
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                    // Server-side refusal fallback, on by default for this model.
                    .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
                    .addUserMessage(context + "\n\nThe person said: \"" + transcript + "\"")
                    .build();
            Message m = client.messages().create(params);
            if (m.stopReason().isPresent() && "refusal".equals(m.stopReason().get().toString())) {
                return "{\"say\": \"Maaf kijiye, is baare mein main madad nahi kar sakta.\", \"action\": null}";
            }
            return m.content().stream()
                    .flatMap(b -> b.text().stream())
                    .map(t -> t.text())
                    .collect(Collectors.joining("\n"));
        } catch (UnauthorizedException | PermissionDeniedException e) {
            throw new BrainException("API key kaam nahi kar rahi. Laptop se nayi key daaliye.");
        } catch (RateLimitException e) {
            throw new BrainException("Abhi bahut zyada requests ho gayi hain, thodi der baad poochiye.");
        } catch (AnthropicIoException e) {
            throw new BrainException("Internet nahi mil raha. Wi-Fi check kijiye.");
        } catch (AnthropicServiceException e) {
            throw new BrainException("Claude se jawab nahi aaya (" + e.statusCode() + "). Phir se try kijiye.");
        } catch (RuntimeException e) {
            throw new BrainException("Kuch gadbad ho gayi. Phir se try kijiye.");
        } finally {
            client.close();
        }
    }
}
