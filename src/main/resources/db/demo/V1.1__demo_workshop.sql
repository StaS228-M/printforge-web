INSERT INTO accounts(email, display_name, password_hash, role) VALUES
    ('operator@printforge.test', 'Олена Коваль', '{disabled}', 'OPERATOR'),
    ('client@printforge.test', 'Марко Гнатюк', '{disabled}', 'CUSTOMER'),
    ('client2@printforge.test', 'Дарина Левчук', '{disabled}', 'CUSTOMER');

INSERT INTO materials (name, stock_grams, price_per_kg) VALUES
    ('PLA · теракотовий', 3200, 920.00),
    ('PETG · графітовий', 1850, 1180.00),
    ('PLA · молочний', 640, 860.00),
    ('TPU · чорний', 230, 1650.00);

INSERT INTO printers (name) VALUES ('Prusa MK4'), ('Bambu Lab P1S'), ('Creality K1');

INSERT INTO printer_materials (material_id, printer_id)
SELECT m.id, p.id FROM (VALUES
    ('PLA · теракотовий', 'Prusa MK4'), ('PLA · теракотовий', 'Bambu Lab P1S'),
    ('PETG · графітовий', 'Bambu Lab P1S'), ('PETG · графітовий', 'Creality K1'),
    ('PLA · молочний', 'Prusa MK4'), ('PLA · молочний', 'Creality K1'),
    ('TPU · чорний', 'Prusa MK4')
) AS pairs (material, printer)
JOIN materials m ON m.name = pairs.material
JOIN printers p ON p.name = pairs.printer;

INSERT INTO print_orders (owner_id, material_id, title, description, grams, price, status, created_at)
SELECT a.id, m.id, seed.title, seed.description, seed.grams,
       round(m.price_per_kg * seed.grams / 1000, 2), seed.status, CURRENT_TIMESTAMP - seed.age
FROM (VALUES
    ('client@printforge.test', 'PLA · теракотовий', 'Органайзер для інструментів', 'Настільний органайзер із шістьма відділеннями.', 180, 'PENDING', interval '25 minutes'),
    ('client2@printforge.test', 'PETG · графітовий', 'Кронштейн для полиці', 'Пара кронштейнів для легкої полиці в майстерні.', 320, 'IN_PROGRESS', interval '3 hours'),
    ('client@printforge.test', 'PLA · молочний', 'Корпус для датчика', 'Корпус і кришка на защіпках.', 95, 'PENDING', interval '5 hours'),
    ('client2@printforge.test', 'TPU · чорний', 'Ніжки для стола', 'Комплект із чотирьох м’яких накладок.', 76, 'PENDING', interval '1 day'),
    ('client@printforge.test', 'PLA · теракотовий', 'Підставка для навушників', 'Стійка для настільного зберігання.', 240, 'COMPLETED', interval '2 days'),
    ('client2@printforge.test', 'PLA · молочний', 'Тримач для кабелів', 'Набір із восьми настінних фіксаторів.', 65, 'CANCELLED', interval '4 days')
) AS seed (email, material, title, description, grams, status, age)
JOIN accounts a ON a.email = seed.email
JOIN materials m ON m.name = seed.material;

INSERT INTO print_jobs (order_id, printer_id, started_at, finished_at)
SELECT o.id, p.id, o.created_at + interval '15 minutes',
       CASE WHEN o.status = 'COMPLETED' THEN o.created_at + interval '2 hours' END
FROM print_orders o
JOIN printers p ON p.name = CASE WHEN o.status = 'IN_PROGRESS' THEN 'Bambu Lab P1S' ELSE 'Prusa MK4' END
WHERE o.status IN ('IN_PROGRESS', 'COMPLETED');
