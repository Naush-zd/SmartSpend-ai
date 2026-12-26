-- SmartSpend AI — store tax and discount from a receipt scan.
-- Run AFTER 20261227_groups_part2.sql. Only adds two nullable columns, so
-- existing receipts keep working (their values stay null).
--
-- The scanner reports them as positive amounts, so that
--   sum(line_items.amount) + tax_amount - discount_amount = total_amount
--   tax_amount       GST, service charge, tip and other charges on top of the items
--   discount_amount  discounts, coupons, offers and round-off taken off

alter table public.receipts
  add column if not exists tax_amount numeric(10,2) check (tax_amount >= 0),
  add column if not exists discount_amount numeric(10,2) check (discount_amount >= 0);
