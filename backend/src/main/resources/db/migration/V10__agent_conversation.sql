CREATE TABLE IF NOT EXISTS agent_conversation_message (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL
        REFERENCES agent_planning_session(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL
        CHECK (role IN ('USER', 'ASSISTANT')),
    content TEXT NOT NULL,
    turn_number INTEGER NOT NULL CHECK (turn_number > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (session_id, turn_number, role)
);

CREATE INDEX IF NOT EXISTS idx_agent_conversation_message_session
    ON agent_conversation_message(session_id, turn_number);
