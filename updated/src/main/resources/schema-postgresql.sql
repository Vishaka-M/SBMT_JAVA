CREATE TABLE IF NOT EXISTS public.bookings (
    shipment_id varchar(40) PRIMARY KEY,
    customer_name varchar(100) NOT NULL,
    customer_phone varchar(30) NOT NULL,
    customer_email varchar(150),
    payload varchar(12000) NOT NULL,
    status varchar(40) NOT NULL,
    created_at timestamptz NOT NULL
);



CREATE TABLE IF NOT EXISTS vehicles (
    id text PRIMARY KEY,
    vehicle_number varchar(100) NOT NULL UNIQUE,
    vehicle_type varchar(100) NOT NULL,
    vehicle_capacity numeric(12, 2) NOT NULL CHECK (vehicle_capacity > 0)
);

CREATE TABLE IF NOT EXISTS drivers (
    id text PRIMARY KEY,
    name varchar(100) NOT NULL,
    phone varchar(100) NOT NULL,
    license_number varchar(100) NOT NULL,
    vehicle_number varchar(100) REFERENCES vehicles (vehicle_number),
    status varchar(20) NOT NULL DEFAULT 'available'
        CHECK (status IN ('available', 'assigned', 'intransit', 'maintenance', 'unavailable'))
);

CREATE TABLE IF NOT EXISTS clients (
    id text PRIMARY KEY,
    name varchar(100) NOT NULL,
    phone varchar(100) NOT NULL,
    email varchar(100) NOT NULL DEFAULT '',
    location varchar(100) NOT NULL DEFAULT ''
);

