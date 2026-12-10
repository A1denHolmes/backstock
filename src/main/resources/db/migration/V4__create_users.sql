CREATE SEQUENCE users_seq INCREMENT BY 50;

CREATE TABLE users
(
    id               bigint PRIMARY KEY    DEFAULT nextval('users_seq'),
    email            varchar(254) NOT NULL UNIQUE,
    password_hash    varchar(255) NOT NULL,
    password_version bigint       NOT NULL DEFAULT 0 CHECK (password_version >= 0),
    role             varchar(20)  NOT NULL CHECK (role IN ('BUYER', 'ADMIN')),
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL
);

ALTER SEQUENCE users_seq OWNED BY users.id;
