package dev.sourceloop.api;

import java.util.List;

import dev.sourceloop.rag.ConversationNotFoundException;
import dev.sourceloop.rag.ConversationView;
import dev.sourceloop.persistence.ConversationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationRepository conversations;

    public ConversationController(ConversationRepository conversations) {
        this.conversations = conversations;
    }

    @GetMapping
    public List<ConversationView.Summary> list(@RequestParam(defaultValue = "30") int limit) {
        return conversations.list(limit);
    }

    @GetMapping("/{id}")
    public ConversationView get(@PathVariable long id) {
        return conversations.find(id).orElseThrow(() -> new ConversationNotFoundException(id));
    }
}
