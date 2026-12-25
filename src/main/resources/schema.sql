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
