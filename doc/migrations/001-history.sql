-- Run once on existing SeekDB installations during a maintenance window.
-- Review the plan on a restored backup. Only unindexed conversations change.
SET SESSION group_concat_max_len = 65535;
UPDATE conversation c
JOIN (
    SELECT conversation_id,
           GROUP_CONCAT(content ORDER BY created_at, id SEPARATOR '\n') AS prompts
    FROM message WHERE type = 'USER'
    GROUP BY conversation_id
) m ON m.conversation_id = c.conversation_id
SET c.content = m.prompts,
    c.title = CASE
        WHEN c.title IS NOT NULL AND c.title <> 'untitled' THEN c.title
        WHEN CHAR_LENGTH(SUBSTRING_INDEX(m.prompts, '\n', 1)) > 28
        THEN CONCAT(LEFT(m.prompts, 28), '…')
        ELSE SUBSTRING_INDEX(m.prompts, '\n', 1)
    END,
    c.updated_at = c.updated_at
WHERE c.content IS NULL;
