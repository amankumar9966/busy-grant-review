ALTER TABLE reviewer_assignments
    ADD COLUMN due_date_revision BIGINT NOT NULL DEFAULT 1
        CHECK (due_date_revision > 0);

ALTER TABLE overdue_alerts
    ADD COLUMN due_date_revision BIGINT NOT NULL DEFAULT 1
        CHECK (due_date_revision > 0);

CREATE FUNCTION advance_assignment_due_date_revision()
RETURNS TRIGGER AS $$
BEGIN
    NEW.due_date_revision := OLD.due_date_revision;

    IF NEW.due_date IS DISTINCT FROM OLD.due_date THEN
        NEW.due_date_revision := OLD.due_date_revision + 1;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER reviewer_assignment_due_date_revision
BEFORE UPDATE ON reviewer_assignments
FOR EACH ROW
EXECUTE FUNCTION advance_assignment_due_date_revision();