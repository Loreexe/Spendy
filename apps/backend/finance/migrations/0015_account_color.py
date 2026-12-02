from django.db import migrations, models


COLORS = ("green", "blue", "plum")


def fill_account_colors(apps, schema_editor):
    Account = apps.get_model("finance", "Account")
    card_index = 0
    for account in Account.objects.order_by("id").iterator():
        if account.type == "cash":
            color = "clay"
        else:
            color = COLORS[card_index % len(COLORS)]
            card_index += 1
        Account.objects.filter(pk=account.pk).update(color=color)


class Migration(migrations.Migration):
    dependencies = [
        ("finance", "0014_alter_transaction_options_category_icon_and_more"),
    ]

    operations = [
        migrations.AddField(
            model_name="account",
            name="color",
            field=models.CharField(
                blank=True,
                choices=[
                    ("green", "Verde"),
                    ("blue", "Blu"),
                    ("plum", "Prugna"),
                    ("clay", "Cognac"),
                    ("forest", "Foresta"),
                ],
                default="",
                max_length=16,
            ),
        ),
        migrations.RunPython(fill_account_colors, migrations.RunPython.noop),
    ]
