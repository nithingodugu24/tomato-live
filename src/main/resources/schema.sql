create table if not exists actors (
    id varchar(36) primary key,
    role_name varchar(16) not null,
    lat double precision not null,
    lng double precision not null,
    capacity int not null
);

create table if not exists orders (
    id varchar(36) primary key,
    customer_id varchar(36) not null references actors(id),
    restaurant_id varchar(36) not null references actors(id),
    rider_id varchar(36) references actors(id),
    request_key varchar(128) not null,
    request_body text not null,
    total decimal(12,2) not null check (total > 0),
    status varchar(16) not null,
    paid boolean not null default false,
    lat double precision not null,
    lng double precision not null,
    created_at bigint not null,
    updated_at bigint not null,
    unique(customer_id, request_key)
);
create index if not exists rider_orders on orders(rider_id, status);

create table if not exists payments (
    event_id varchar(160) primary key,
    order_id varchar(36) not null unique references orders(id),
    amount decimal(12,2) not null,
    paid_at bigint not null
);

create table if not exists dispatch_queue (
    order_id varchar(36) primary key references orders(id),
    due_at bigint not null
);
create index if not exists due_jobs on dispatch_queue(due_at);

create table if not exists offers (
    order_id varchar(36) primary key references orders(id),
    offer_id varchar(36) unique not null,
    rider_id varchar(36) not null references actors(id),
    expires_at bigint not null
);
create index if not exists rider_offers on offers(rider_id, expires_at);
create index if not exists active_orders on orders(status, rider_id);

create table if not exists attempts (
    order_id varchar(36) references orders(id),
    rider_id varchar(36) references actors(id),
    sent_at bigint not null,
    primary key(order_id, rider_id)
);
