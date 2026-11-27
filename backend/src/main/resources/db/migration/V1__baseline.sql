

SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TABLE tenant (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  code VARCHAR(64) NOT NULL,
  name VARCHAR(128) NOT NULL,
  contact_name VARCHAR(80), contact_email VARCHAR(128), contact_phone VARCHAR(32),
  plan VARCHAR(32) NOT NULL DEFAULT 'STANDARD',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  domain VARCHAR(128), settings JSON, expires_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  updated_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  deleted TINYINT NOT NULL DEFAULT 0, deleted_at DATETIME(3),
  deleted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  active_code VARCHAR(64) GENERATED ALWAYS AS (CASE WHEN deleted=0 THEN code END) STORED,
  active_domain VARCHAR(128) GENERATED ALWAYS AS (CASE WHEN deleted=0 THEN domain END) STORED,
  PRIMARY KEY (id), UNIQUE KEY uk_tenant_code(active_code), UNIQUE KEY uk_tenant_domain(active_domain),
  CONSTRAINT ck_tenant_status CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
  CONSTRAINT ck_tenant_deleted CHECK (deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE sys_role (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  name VARCHAR(64) NOT NULL,
  deleted TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY(id), UNIQUE KEY uk_role_code(code),
  CONSTRAINT ck_role_code CHECK (code IN ('PLATFORM_ADMIN','TENANT_ADMIN','EVENT_STAFF')),
  CONSTRAINT ck_role_deleted CHECK (deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE sys_user (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  role_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  username VARCHAR(64) NOT NULL, password_hash VARCHAR(255) NOT NULL, display_name VARCHAR(80) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1, failed_attempts SMALLINT UNSIGNED NOT NULL DEFAULT 0,
  locked_until DATETIME(3), last_login_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted TINYINT NOT NULL DEFAULT 0, deleted_at DATETIME(3),
  deleted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  active_username VARCHAR(160) GENERATED ALWAYS AS
    (CASE WHEN deleted=0 THEN CONCAT(COALESCE(tenant_id,'00000000-0000-0000-0000-000000000000'),':',username) END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_user_name(active_username), UNIQUE KEY uk_user_tenant_id(tenant_id,id),
  KEY idx_user_role(role_id),
  CONSTRAINT fk_user_tenant FOREIGN KEY(tenant_id) REFERENCES tenant(id),
  CONSTRAINT fk_user_role FOREIGN KEY(role_id) REFERENCES sys_role(id),
  CONSTRAINT ck_user_status CHECK(status IN (0,1)), CONSTRAINT ck_user_deleted CHECK(deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE sys_refresh_token (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  family_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  replaced_by_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
  revoked TINYINT NOT NULL DEFAULT 0, revoked_at DATETIME(3), expires_at DATETIME(3) NOT NULL,
  ip VARCHAR(45), user_agent VARCHAR(255),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(id), UNIQUE KEY uk_refresh_hash(token_hash), KEY idx_refresh_family(family_id),
  KEY idx_refresh_user(user_id,expires_at),
  CONSTRAINT fk_refresh_user FOREIGN KEY(user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_refresh_revoked CHECK(revoked IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE operator_device (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  label VARCHAR(80) NOT NULL,
  proof_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE', expires_at DATETIME(3) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), last_seen_at DATETIME(3), revoked_at DATETIME(3),
  PRIMARY KEY(id), UNIQUE KEY uk_operator_device_proof(proof_hash),
  UNIQUE KEY uk_operator_device_owner(tenant_id,user_id,id),
  CONSTRAINT fk_operator_device_owner FOREIGN KEY(tenant_id,user_id) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT ck_operator_device_status CHECK(status IN ('ACTIVE','REVOKED'))
) ENGINE=InnoDB;

CREATE TABLE event (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  code VARCHAR(64) NOT NULL, name VARCHAR(128) NOT NULL, venue VARCHAR(255),
  starts_at DATETIME(3), ends_at DATETIME(3),
  settings JSON NOT NULL DEFAULT (JSON_OBJECT('queueEntryMode','MANUAL','completionMode','MANUAL',
    'repeatAdmission','ADMIN_APPROVAL','queueOrder','SERVER_POSITION','skipPolicy','KEEP_SLOT','displayPreviewLimit',5)),
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT', state_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
  queue_version BIGINT UNSIGNED NOT NULL DEFAULT 0, stage_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
  settings_revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  updated_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  deleted TINYINT NOT NULL DEFAULT 0, deleted_at DATETIME(3),
  deleted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  active_code VARCHAR(64) GENERATED ALWAYS AS(CASE WHEN deleted=0 THEN code END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_event_tenant_id(tenant_id,id), UNIQUE KEY uk_event_code(tenant_id,active_code),
  CONSTRAINT fk_event_tenant FOREIGN KEY(tenant_id) REFERENCES tenant(id),
  CONSTRAINT ck_event_status CHECK(status IN ('DRAFT','READY','ONGOING','CLOSED','ARCHIVED')),
  CONSTRAINT ck_event_deleted CHECK(deleted IN (0,1)),
  CONSTRAINT ck_event_dates CHECK(starts_at IS NULL OR ends_at IS NULL OR ends_at>=starts_at),
  CONSTRAINT ck_event_settings CHECK(JSON_TYPE(settings)='OBJECT' AND
    JSON_CONTAINS_PATH(settings,'all','$.queueEntryMode','$.completionMode','$.repeatAdmission',
      '$.queueOrder','$.skipPolicy','$.displayPreviewLimit')=1 AND
    JSON_UNQUOTE(JSON_EXTRACT(settings,'$.queueEntryMode')) IN ('MANUAL','ON_CHECKIN') AND
    JSON_UNQUOTE(JSON_EXTRACT(settings,'$.completionMode'))='MANUAL' AND
    JSON_UNQUOTE(JSON_EXTRACT(settings,'$.repeatAdmission'))='ADMIN_APPROVAL' AND
    JSON_UNQUOTE(JSON_EXTRACT(settings,'$.queueOrder'))='SERVER_POSITION' AND
    JSON_UNQUOTE(JSON_EXTRACT(settings,'$.skipPolicy'))='KEEP_SLOT' AND
    JSON_TYPE(JSON_EXTRACT(settings,'$.displayPreviewLimit'))='INTEGER' AND
    CAST(JSON_UNQUOTE(JSON_EXTRACT(settings,'$.displayPreviewLimit')) AS UNSIGNED)<=10)
) ENGINE=InnoDB;

CREATE TABLE event_member (
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  role_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  enabled TINYINT NOT NULL DEFAULT 1,
  granted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY(tenant_id,event_id,user_id,role_code), KEY idx_member_user(tenant_id,user_id,enabled),
  CONSTRAINT fk_member_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT fk_member_user FOREIGN KEY(tenant_id,user_id) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_member_grantor FOREIGN KEY(tenant_id,granted_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT ck_member_role CHECK(role_code IN ('ENTRY_STAFF','QUEUE_STAFF','STAGE_STAFF')),
  CONSTRAINT ck_member_enabled CHECK(enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE display_device (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  name VARCHAR(80) NOT NULL,
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE', expires_at DATETIME(3) NOT NULL,
  created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), revoked_at DATETIME(3),
  PRIMARY KEY(id), UNIQUE KEY uk_device_hash(token_hash), KEY idx_device_event(tenant_id,event_id,status),
  CONSTRAINT fk_device_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT fk_device_creator FOREIGN KEY(tenant_id,created_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT ck_device_status CHECK(status IN ('ACTIVE','REVOKED'))
) ENGINE=InnoDB;

CREATE TABLE participant (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  code VARCHAR(32) NOT NULL, name VARCHAR(80) NOT NULL, email VARCHAR(128), seat_no VARCHAR(32), note VARCHAR(500),
  college VARCHAR(128), program VARCHAR(128),
  photo_asset_key VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin,
  checked_in TINYINT NOT NULL DEFAULT 0, checked_in_at DATETIME(3),
  checked_in_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  checkin_round INT UNSIGNED NOT NULL DEFAULT 1, stage_round INT UNSIGNED NOT NULL DEFAULT 1,
  stage_status VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT UNSIGNED NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  updated_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  deleted TINYINT NOT NULL DEFAULT 0, deleted_at DATETIME(3),
  deleted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  active_code VARCHAR(32) GENERATED ALWAYS AS(CASE WHEN deleted=0 THEN code END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_participant_scope(tenant_id,event_id,id),
  UNIQUE KEY uk_participant_code(tenant_id,event_id,active_code),
  KEY idx_participant_stats(tenant_id,event_id,deleted,checked_in,stage_status),
  KEY idx_participant_name(tenant_id,event_id,name),
  CONSTRAINT fk_participant_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT fk_participant_operator FOREIGN KEY(tenant_id,checked_in_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT ck_participant_rounds CHECK(checkin_round>=1 AND stage_round>=1),
  CONSTRAINT ck_participant_checked CHECK(checked_in IN (0,1)),
  CONSTRAINT ck_participant_stage CHECK(stage_status IN ('NONE','WAITING','SKIPPED','ON_STAGE','DONE','CANCELLED')),
  CONSTRAINT ck_participant_deleted CHECK(deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE command_result (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  scope_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  scope_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (COALESCE(event_id,tenant_id,'00000000-0000-0000-0000-000000000000')) STORED,
  actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  device_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  operation VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  idempotency_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'IN_PROGRESS',
  http_status SMALLINT UNSIGNED, result_code VARCHAR(64), response_body JSON,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), completed_at DATETIME(3),
  PRIMARY KEY(id), UNIQUE KEY uk_command_request(scope_key,actor_id,operation,idempotency_key),
  UNIQUE KEY uk_command_event_id(tenant_id,event_id,id),
  KEY idx_command_event(tenant_id,event_id,created_at),
  CONSTRAINT fk_command_actor FOREIGN KEY(actor_id) REFERENCES sys_user(id),
  CONSTRAINT fk_command_device FOREIGN KEY(tenant_id,actor_id,device_id) REFERENCES operator_device(tenant_id,user_id,id),
  CONSTRAINT fk_command_tenant FOREIGN KEY(tenant_id) REFERENCES tenant(id),
  CONSTRAINT fk_command_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT ck_command_scope CHECK(
    (scope_kind='PLATFORM' AND tenant_id IS NULL AND event_id IS NULL) OR
    (scope_kind='TENANT' AND tenant_id IS NOT NULL AND event_id IS NULL) OR
    (scope_kind='EVENT' AND tenant_id IS NOT NULL AND event_id IS NOT NULL)),
  CONSTRAINT ck_command_status CHECK(status IN ('IN_PROGRESS','SUCCEEDED','REJECTED')),
  CONSTRAINT ck_command_terminal CHECK(status='IN_PROGRESS' OR
    (http_status IS NOT NULL AND result_code IS NOT NULL AND response_body IS NOT NULL AND completed_at IS NOT NULL))
) ENGINE=InnoDB;

CREATE TABLE scan_reentry_request (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  scope VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  base_checkin_round INT UNSIGNED NOT NULL, base_stage_round INT UNSIGNED NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING', request_reason VARCHAR(500) NOT NULL,
  version INT UNSIGNED NOT NULL DEFAULT 0,
  requested_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  approved_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, approved_at DATETIME(3),
  decided_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, decided_at DATETIME(3), decision_reason VARCHAR(500),
  expires_at DATETIME(3) NOT NULL,
  consumed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, consumed_at DATETIME(3),
  consumed_command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  open_request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN status IN ('PENDING','APPROVED') THEN CONCAT(participant_id,':',scope) END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_reentry_scope(tenant_id,event_id,participant_id,id),
  UNIQUE KEY uk_reentry_open(open_request_key), UNIQUE KEY uk_reentry_command(consumed_command_id),
  KEY idx_reentry_event(tenant_id,event_id,status,expires_at),
  CONSTRAINT fk_reentry_participant FOREIGN KEY(tenant_id,event_id,participant_id) REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_reentry_requester FOREIGN KEY(tenant_id,requested_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_reentry_approver FOREIGN KEY(tenant_id,approved_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_reentry_decider FOREIGN KEY(tenant_id,decided_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_reentry_consumer FOREIGN KEY(tenant_id,consumed_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_reentry_command FOREIGN KEY(tenant_id,event_id,consumed_command_id) REFERENCES command_result(tenant_id,event_id,id),
  CONSTRAINT ck_reentry_scope CHECK(scope IN ('CHECKIN','STAGE_QUEUE')),
  CONSTRAINT ck_reentry_rounds CHECK(base_checkin_round>=1 AND base_stage_round>=1),
  CONSTRAINT ck_reentry_status CHECK(status IN ('PENDING','APPROVED','REJECTED','REVOKED','EXPIRED','CONSUMED')),
  CONSTRAINT ck_reentry_approved CHECK(status NOT IN ('APPROVED','REVOKED','CONSUMED') OR
    (approved_by IS NOT NULL AND approved_at IS NOT NULL)),
  CONSTRAINT ck_reentry_consumed CHECK(
    (status='CONSUMED' AND consumed_command_id IS NOT NULL AND consumed_by IS NOT NULL AND consumed_at IS NOT NULL) OR
    (status<>'CONSUMED' AND consumed_command_id IS NULL AND consumed_by IS NULL AND consumed_at IS NULL))
) ENGINE=InnoDB;

CREATE TABLE participant_qr (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  token_version INT UNSIGNED NOT NULL,
  signing_key_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  canonical_payload VARCHAR(768) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), expires_at DATETIME(3) NOT NULL,
  issued_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, revoked_at DATETIME(3),
  deleted TINYINT NOT NULL DEFAULT 0,
  active_participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN status='ACTIVE' THEN participant_id END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_qr_hash(token_hash), UNIQUE KEY uk_qr_active(active_participant_id),
  UNIQUE KEY uk_qr_version(participant_id,token_version),
  CONSTRAINT fk_qr_participant FOREIGN KEY(tenant_id,event_id,participant_id) REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_qr_issuer FOREIGN KEY(tenant_id,issued_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT ck_qr_status CHECK(status IN ('ACTIVE','REVOKED')),
  CONSTRAINT ck_qr_version CHECK(token_version>=1),
  CONSTRAINT ck_qr_expiry CHECK(expires_at>issued_at), CONSTRAINT ck_qr_deleted CHECK(deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE checkin_record (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  checkin_round INT UNSIGNED NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'VALID',
  checked_in_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  checked_in_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  method VARCHAR(16) NOT NULL DEFAULT 'QR',
  command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  authorized_by_request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  voided_by_request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, voided_at DATETIME(3),
  deleted TINYINT NOT NULL DEFAULT 0,
  valid_participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN status='VALID' THEN participant_id END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_checkin_valid(valid_participant_id),
  UNIQUE KEY uk_checkin_round(participant_id,checkin_round),
  UNIQUE KEY uk_checkin_scope_round_id(tenant_id,event_id,participant_id,checkin_round,id),
  UNIQUE KEY uk_checkin_command(command_id), UNIQUE KEY uk_checkin_authorized(authorized_by_request_id),
  KEY idx_checkin_event(tenant_id,event_id,checked_in_at),
  CONSTRAINT fk_checkin_participant FOREIGN KEY(tenant_id,event_id,participant_id) REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_checkin_operator FOREIGN KEY(tenant_id,checked_in_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_checkin_command FOREIGN KEY(tenant_id,event_id,command_id) REFERENCES command_result(tenant_id,event_id,id),
  CONSTRAINT fk_checkin_authorized FOREIGN KEY(tenant_id,event_id,participant_id,authorized_by_request_id)
    REFERENCES scan_reentry_request(tenant_id,event_id,participant_id,id),
  CONSTRAINT fk_checkin_voided FOREIGN KEY(tenant_id,event_id,participant_id,voided_by_request_id)
    REFERENCES scan_reentry_request(tenant_id,event_id,participant_id,id),
  CONSTRAINT ck_checkin_status CHECK(status IN ('VALID','VOID')),
  CONSTRAINT ck_checkin_method CHECK(method IN ('QR','MANUAL')),
  CONSTRAINT ck_checkin_void CHECK(
    (status='VALID' AND voided_by_request_id IS NULL AND voided_at IS NULL) OR
    (status='VOID' AND voided_by_request_id IS NOT NULL AND voided_at IS NOT NULL)),
  CONSTRAINT ck_checkin_deleted CHECK(deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE stage_queue (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  checkin_record_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  checkin_round INT UNSIGNED NOT NULL, stage_round INT UNSIGNED NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'WAITING', version INT UNSIGNED NOT NULL DEFAULT 0,
  queue_position BIGINT UNSIGNED,
  queued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), called_at DATETIME(3), done_at DATETIME(3), cancelled_at DATETIME(3),
  skipped_at DATETIME(3), resumed_at DATETIME(3),
  enqueued_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  called_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  completed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  skipped_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  queue_change_reason VARCHAR(500),
  command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  authorized_by_request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  released_by_request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, released_at DATETIME(3),
  deleted TINYINT NOT NULL DEFAULT 0,
  admission_participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN released_by_request_id IS NULL THEN participant_id END) STORED,
  on_stage_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN status='ON_STAGE' THEN event_id END) STORED,
  PRIMARY KEY(id), UNIQUE KEY uk_stage_admission(admission_participant_id),
  UNIQUE KEY uk_stage_single_on_stage(on_stage_key), UNIQUE KEY uk_stage_round(participant_id,stage_round),
  UNIQUE KEY uk_stage_position(event_id,queue_position),
  UNIQUE KEY uk_stage_command(command_id), UNIQUE KEY uk_stage_authorized(authorized_by_request_id),
  KEY idx_stage_waiting(tenant_id,event_id,status,queue_position,id),
  CONSTRAINT fk_stage_participant FOREIGN KEY(tenant_id,event_id,participant_id) REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_stage_checkin FOREIGN KEY(tenant_id,event_id,participant_id,checkin_round,checkin_record_id)
    REFERENCES checkin_record(tenant_id,event_id,participant_id,checkin_round,id),
  CONSTRAINT fk_stage_enqueuer FOREIGN KEY(tenant_id,enqueued_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_stage_caller FOREIGN KEY(tenant_id,called_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_stage_completer FOREIGN KEY(tenant_id,completed_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_stage_skipper FOREIGN KEY(tenant_id,skipped_by) REFERENCES sys_user(tenant_id,id),
  CONSTRAINT fk_stage_command FOREIGN KEY(tenant_id,event_id,command_id) REFERENCES command_result(tenant_id,event_id,id),
  CONSTRAINT fk_stage_authorized FOREIGN KEY(tenant_id,event_id,participant_id,authorized_by_request_id)
    REFERENCES scan_reentry_request(tenant_id,event_id,participant_id,id),
  CONSTRAINT fk_stage_released FOREIGN KEY(tenant_id,event_id,participant_id,released_by_request_id)
    REFERENCES scan_reentry_request(tenant_id,event_id,participant_id,id),
  CONSTRAINT ck_stage_status CHECK(status IN ('WAITING','SKIPPED','ON_STAGE','DONE','CANCELLED')),
  CONSTRAINT ck_stage_position CHECK(
    (status='WAITING' AND queue_position IS NOT NULL AND queue_position>0) OR
    (status<>'WAITING' AND queue_position IS NULL)),
  CONSTRAINT ck_stage_release CHECK(
    (released_by_request_id IS NULL AND released_at IS NULL) OR
    (released_by_request_id IS NOT NULL AND released_at IS NOT NULL AND status IN ('DONE','CANCELLED'))),
  CONSTRAINT ck_stage_rounds CHECK(checkin_round>=1 AND stage_round>=1),
  CONSTRAINT ck_stage_deleted CHECK(deleted IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE outbox_event (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  aggregate_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  aggregate_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  aggregate_version BIGINT UNSIGNED,
  event_type VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  routing_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  payload JSON NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'NEW', retry_count INT UNSIGNED NOT NULL DEFAULT 0,
  available_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  lock_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, locked_until DATETIME(3),
  last_error VARCHAR(500), created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), sent_at DATETIME(3),
  PRIMARY KEY(id), KEY idx_outbox_ready(status,available_at), KEY idx_outbox_lease(status,locked_until),
  KEY idx_outbox_event(tenant_id,event_id,created_at), KEY idx_outbox_aggregate(aggregate_type,aggregate_id),
  CONSTRAINT fk_outbox_tenant FOREIGN KEY(tenant_id) REFERENCES tenant(id),
  CONSTRAINT fk_outbox_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT fk_outbox_command FOREIGN KEY(tenant_id,event_id,command_id) REFERENCES command_result(tenant_id,event_id,id),
  CONSTRAINT ck_outbox_scope CHECK(event_id IS NULL OR tenant_id IS NOT NULL),
  CONSTRAINT ck_outbox_status CHECK(status IN ('NEW','SENDING','RETRY','SENT','DEAD')),
  CONSTRAINT ck_outbox_lock CHECK(
    (status='SENDING' AND lock_token IS NOT NULL AND locked_until IS NOT NULL) OR
    (status<>'SENDING' AND lock_token IS NULL AND locked_until IS NULL))
) ENGINE=InnoDB;

CREATE TABLE consumer_inbox (
  consumer_name VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  processed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(consumer_name,message_id), KEY idx_inbox_time(processed_at),
  CONSTRAINT ck_inbox_scope CHECK(event_id IS NULL OR tenant_id IS NOT NULL)
) ENGINE=InnoDB;

CREATE TABLE audit_log (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  scope_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  actor_name VARCHAR(80), role_code VARCHAR(32),
  device_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin, device_label VARCHAR(80),
  participant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  trace_id VARCHAR(64), action VARCHAR(64) NOT NULL, target_type VARCHAR(32),
  outcome VARCHAR(16) NOT NULL DEFAULT 'SUCCESS', result_code VARCHAR(64),
  credential_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
  target_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
  before_state JSON, after_state JSON, detail JSON, ip VARCHAR(45), user_agent VARCHAR(255),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(id), KEY idx_audit_scope(tenant_id,event_id,created_at),
  KEY idx_audit_actor(actor_id,created_at), KEY idx_audit_target(target_type,target_id),
  KEY idx_audit_person(tenant_id,event_id,participant_id,created_at),
  KEY idx_audit_action(tenant_id,event_id,action,created_at),
  KEY idx_audit_device(tenant_id,event_id,device_id,created_at),
  CONSTRAINT fk_audit_actor FOREIGN KEY(actor_id) REFERENCES sys_user(id),
  CONSTRAINT fk_audit_device FOREIGN KEY(tenant_id,actor_id,device_id) REFERENCES operator_device(tenant_id,user_id,id),
  CONSTRAINT fk_audit_person FOREIGN KEY(tenant_id,event_id,participant_id) REFERENCES participant(tenant_id,event_id,id),
  CONSTRAINT fk_audit_tenant FOREIGN KEY(tenant_id) REFERENCES tenant(id),
  CONSTRAINT fk_audit_event FOREIGN KEY(tenant_id,event_id) REFERENCES event(tenant_id,id),
  CONSTRAINT fk_audit_command FOREIGN KEY(tenant_id,event_id,command_id) REFERENCES command_result(tenant_id,event_id,id),
  CONSTRAINT ck_audit_outcome CHECK(outcome IN ('SUCCESS','REJECTED','SECURITY')),
  CONSTRAINT ck_audit_scope CHECK(
    (scope_kind='PLATFORM' AND event_id IS NULL) OR
    (scope_kind='TENANT' AND tenant_id IS NOT NULL AND event_id IS NULL) OR
    (scope_kind='EVENT' AND tenant_id IS NOT NULL AND event_id IS NOT NULL))
) ENGINE=InnoDB;
