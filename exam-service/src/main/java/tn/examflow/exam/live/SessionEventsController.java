package tn.examflow.exam.live;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.stereotype.Controller;
import tn.examflow.exam.port.SessionPort;
import tn.examflow.exam.port.SessionEvent;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Controller
@RequestMapping("/sessions")
public class SessionEventsController {

    private final SessionPort sessionPort;

    public SessionEventsController(SessionPort sessionPort) {
        this.sessionPort = sessionPort;
    }

    @GetMapping(value = "/{sid}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamEvents(@PathVariable String sid, @RequestParam String studentId) {
        // 1. On crée l'émetteur SSE avec un long timeout (1 heure)
        SseEmitter emitter = new SseEmitter(TimeUnit.HOURS.toMillis(1));

        // 2. On écoute le service gRPC via l'interface d'Amine
        SessionPort.Subscription subscription = sessionPort.watchSession(sid, new SessionPort.Listener() {
            @Override
            public void onEvent(SessionEvent event) {
                try {
                    // On traduit l'événement pour le navigateur
                    if (event instanceof SessionEvent.TimerTick tick) {
                        // Envoie "tick" avec le temps restant
                        emitter.send(SseEmitter.event().name("tick").data(tick.remainingMs()));
                    } 
                    else if (event instanceof SessionEvent.Warning warning) {
                        emitter.send(SseEmitter.event().name("warning").data(warning.message()));
                    } 
                    else if (event instanceof SessionEvent.Closed closed) {
                        emitter.send(SseEmitter.event().name("closed").data(closed.reason()));
                        emitter.complete(); // Fin du flux
                    }
                } catch (IOException e) {
                    emitter.completeWithError(e);
                }
            }

            @Override
            public void onError(Throwable error) {
                try {
                    // Si le service gRPC coupe, on prévient le navigateur de se reconnecter
                    emitter.send(SseEmitter.event().name("unavailable").data("retryAfterSec: 5"));
                } catch (Exception ignored) {}
                emitter.completeWithError(error);
            }

            @Override
            public void onCompleted() {
                emitter.complete();
            }
        });

        // 3. Quand le navigateur ferme la page, on annule le flux gRPC pour ne pas fuiter de mémoire
        emitter.onCompletion(subscription::close);
        emitter.onTimeout(subscription::close);
        emitter.onError((ex) -> subscription.close());

        return emitter;
    }
}