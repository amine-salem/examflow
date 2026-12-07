package tn.examflow.session.v1.monitoring;

import org.springframework.stereotype.Service;
import tn.examflow.session.v1.SessionEvent;
import tn.examflow.session.v1.WatchRequest;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@Service
public class EventBroadcasterImpl implements EventBroadcaster {

    // On garde une liste des gens qui écoutent (étudiants ou profs)
    private final Map<String, Consumer<SessionEvent>> listeners = new ConcurrentHashMap<>();

    public void register(String id, Consumer<SessionEvent> listener) {
        listeners.put(id, listener);
    }

    public void unregister(String id) {
        listeners.remove(id);
    }

    @Override
    public void broadcastEvent(String sessionId, Object event) {
        // Si l'événement est un SessionEvent, on l'envoie à ceux qui écoutent cette session
        if (event instanceof SessionEvent) {
            Consumer<SessionEvent> listener = listeners.get(sessionId);
            if (listener != null) {
                listener.accept((SessionEvent) event);
            }
        }
    }
}