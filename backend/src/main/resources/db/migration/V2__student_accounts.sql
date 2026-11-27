-- Additive migration: keep the applied V1 checksum and existing participants intact.
ALTER TABLE sys_role DROP CHECK ck_role_code;
ALTER TABLE sys_role ADD CONSTRAINT ck_role_code
  CHECK (code IN ('PLATFORM_ADMIN','TENANT_ADMIN','EVENT_STAFF','STUDENT'));

INSERT INTO sys_role(id,code,name)
VALUES('a0000000-0000-7000-8000-000000000006','STUDENT','学生');

CREATE TABLE student_participant (
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  issued_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(participant_id),
  UNIQUE KEY uk_student_event(tenant_id,user_id,event_id),
  CONSTRAINT fk_student_participant FOREIGN KEY(tenant_id,event_id,participant_id)
    REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_student_user FOREIGN KEY(tenant_id,user_id) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_student_issuer FOREIGN KEY(tenant_id,issued_by) REFERENCES sys_user(tenant_id,id)
) ENGINE=InnoDB;
