package com.talkwithdoc.talkwithdoc.event;

import java.util.UUID;

public record DocumentUploadedEvent(UUID documentId) {}