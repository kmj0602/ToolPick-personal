CREATE TABLE demo_repo_classification (
    repo_id BIGINT PRIMARY KEY
        REFERENCES repo(id) ON DELETE CASCADE,

    category_slug VARCHAR(30) NOT NULL
        CHECK (
            category_slug IN (
                'ai-agent',
                'dev-tools',
                'frontend',
                'backend',
                'data',
                'devops',
                'security',
                'productivity',
                'unknown'
            )
        ),

    analyzed_at TIMESTAMP WITH TIME ZONE NOT NULL
        DEFAULT CURRENT_TIMESTAMP
);