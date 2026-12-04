package com.lixu.ceremony.event;

import com.lixu.ceremony.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
public class EventCreationController {
    private final EventCreationService events;

    public EventCreationController(EventCreationService events) { this.events = events; }

    @PostMapping
    public ResponseEntity<Object> create(@RequestBody EventCreationService.CreateRequest request) {
        return ResponseEntity.status(201).body(ApiResponse.data(events.create(request)));
    }
}
