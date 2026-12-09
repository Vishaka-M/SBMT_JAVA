-- Run in Balaji_Transport_Tracking. Booking records remain the source of truth.
BEGIN;

-- Prevent booking writes from slipping between the backfill and trigger setup.
LOCK TABLE public.bookings IN SHARE ROW EXCLUSIVE MODE;

CREATE OR REPLACE FUNCTION public.sbmt_tracking_money(value text)
RETURNS numeric
LANGUAGE sql IMMUTABLE STRICT
AS $$
    SELECT CASE WHEN btrim(value) ~ '^[0-9]{1,14}(\.[0-9]{1,8})?$'
                THEN round(btrim(value)::numeric, 2) END
$$;

CREATE OR REPLACE VIEW public.sbmt_order_tracking_source AS
WITH booking_data AS (
    SELECT b.shipment_id, b.created_at, b.customer_name, b.customer_phone, b.status,
           b.payload::jsonb AS details
    FROM public.bookings b
), amounts AS (
    SELECT b.*,
           public.sbmt_tracking_money(details->>'amount') AS charge,
           public.sbmt_tracking_money(details->>'driverPayment') AS driver_cost,
           public.sbmt_tracking_money(details->>'directCosts') AS other_cost,
           coalesce(public.sbmt_tracking_money(details->>'advancePaid'), 0)
               + payments.total AS recorded_receipts
    FROM booking_data b
    CROSS JOIN LATERAL (
        SELECT coalesce(sum(public.sbmt_tracking_money(entry->>'amount')), 0) AS total
        FROM jsonb_array_elements(
            CASE WHEN jsonb_typeof(b.details->'customerPayments') = 'array'
                 THEN b.details->'customerPayments'
                 ELSE '[]'::jsonb END
        ) AS entries(entry)
    ) payments
)
SELECT shipment_id AS order_id,
       created_at AS order_date_time,
       customer_name AS client_name,
       customer_phone AS client_phone_number,
       nullif(btrim(details->>'companyName'), '') AS client_company_name,
       status AS order_status,
       coalesce(nullif(btrim(details->>'paymentStatus'), ''), 'Pending') AS payment_status,
       charge AS amount,
       recorded_receipts AS amount_paid,
       CASE WHEN lower(btrim(details->>'paymentStatus')) = 'paid' THEN 0
            WHEN charge IS NOT NULL THEN greatest(charge - recorded_receipts, 0) END AS pending_amount,
       driver_cost AS amount_to_driver,
       CASE WHEN charge > 0 AND driver_cost IS NOT NULL THEN charge - driver_cost END AS amount_to_owner,
       other_cost AS other_direct_costs,
       CASE WHEN charge > 0 AND driver_cost IS NOT NULL
            THEN charge - driver_cost - coalesce(other_cost, 0) END AS estimated_profit,
       nullif(btrim(details->>'assignedDriver'), '') AS driver_name,
       nullif(btrim(details->>'assignedVehicle'), '') AS vehicle_number
FROM amounts;

CREATE TABLE IF NOT EXISTS public.order_tracking (
    order_id varchar(40) PRIMARY KEY REFERENCES public.bookings (shipment_id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    order_date_time timestamptz NOT NULL,
    client_name text,
    client_phone_number text,
    client_company_name text,
    order_status text,
    payment_status text,
    amount numeric,
    amount_paid numeric,
    pending_amount numeric,
    amount_to_driver numeric,
    amount_to_owner numeric,
    other_direct_costs numeric,
    estimated_profit numeric,
    driver_name text,
    vehicle_number text
);

CREATE OR REPLACE FUNCTION public.sbmt_sync_order_tracking()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM public.order_tracking WHERE order_id = NEW.shipment_id;
    INSERT INTO public.order_tracking
    SELECT * FROM public.sbmt_order_tracking_source WHERE order_id = NEW.shipment_id;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS sbmt_sync_order_tracking ON public.bookings;
CREATE TRIGGER sbmt_sync_order_tracking
AFTER INSERT OR UPDATE ON public.bookings
FOR EACH ROW EXECUTE FUNCTION public.sbmt_sync_order_tracking();

-- Rebuild just the tracking rows when the script is rerun.
DELETE FROM public.order_tracking;
INSERT INTO public.order_tracking
SELECT * FROM public.sbmt_order_tracking_source;

COMMIT;

SELECT * FROM public.order_tracking ORDER BY order_date_time DESC;
