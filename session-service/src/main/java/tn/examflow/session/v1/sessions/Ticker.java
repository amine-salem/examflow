package tn.examflow.session.v1.sessions;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Ticker {

    // S'exécute exactement au début de chaque seconde
    @Scheduled(cron = "* * * * * *") 
    public void sendTicks() {
        // Plus tard : récupérer les sessions "OPEN" et envoyer un TimerTick via gRPC
        // Pour l'instant, on prépare juste le squelette.
    }
}
