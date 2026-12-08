package tn.examflow.session.v1.monitoring;

import org.springframework.stereotype.Service;
import tn.examflow.session.v1.SessionEvent;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@Service
public class EventBroadcasterImpl implements EventBroadcaster {

    // On utilise un Set pour gérer plusieurs auditeurs (ex: plusieurs onglets) sur la même clé
    private final Map<String, Set<Consumer<SessionEvent>>> listeners = new ConcurrentHashMap<>();

    public void register(String id, Consumer<SessionEvent> listener) {
        // computeIfAbsent crée le Set s'il n'existe pas, puis ajoute l'auditeur
        listeners.computeIfAbsent(id, k -> ConcurrentHashMap.newKeySet()).add(listener);
    }

    public void unregister(String id, Consumer<SessionEvent> listener) {
        Set<Consumer<SessionEvent>> sessionListeners = listeners.get(id);
        if (sessionListeners != null) {
            sessionListeners.remove(listener);
            // Si plus personne n'écoute, on nettoie la map
            if (sessionListeners.isEmpty()) {
                listeners.remove(id);
            }
        }
    }

    @Override
    public void broadcastEvent(String id, Object event) {
        if (event instanceof SessionEvent) {
            Set<Consumer<SessionEvent>> sessionListeners = listeners.get(id);
            if (sessionListeners != null) {
                // On envoie l'événement à TOUS les auditeurs de cette clé
                for (Consumer<SessionEvent> listener : sessionListeners) {
                    listener.accept((SessionEvent) event);
                }
            }
        }
    }
}