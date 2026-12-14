"""Servizi backend per gruppi, conti di gruppo, spese e pareggiamenti.

Il modello riusa il ledger esistente: i conti di gruppo sono ``Account`` con
``group`` valorizzato e i movimenti di gruppo sono ``Transaction`` con
``group`` valorizzato e ``profile`` nullo. I manager predefiniti di ``Account``
e ``Transaction`` escludono i dati di gruppo, quindi il profilo personale
continua a vedere solo i propri conti e movimenti.
"""
from __future__ import annotations

from collections import defaultdict
from datetime import date, timedelta
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP

from django.db import transaction as db_transaction
from django.db.models import Count, Exists, F, OuterRef, Q, Sum
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from .models import (
    ZERO,
    Account,
    Group,
    GroupCashRequest,
    GroupExpense,
    GroupInvitation,
    GroupMember,
    GroupNotification,
    GroupSettlement,
    GroupShare,
    Line,
    Profile,
    Transaction,
    allowed_account_colors,
)
from .services import (
    assert_accounts_non_negative,
    current_local_time,
    lock_container_rows,
)

MONEY = Decimal("0.01")
INVITATION_DAYS = 7
MAX_GROUPS_PER_USER = 10
MAX_MEMBERS_PER_GROUP = 20
MAX_ACCOUNTS_PER_GROUP = 20
MAX_OPEN_SHARES = 100


def money(value) -> Decimal:
    return Decimal(value).quantize(MONEY, rounding=ROUND_HALF_UP)


def _fmt(value) -> str:
    return f"{Decimal(value):.2f}"


def _error(field: str, message: str, code: str = "invalid") -> ValidationError:
    return ValidationError({field: message, "code": code})


def _profile(user) -> Profile:
    profile = getattr(user, "finance_profile", None)
    if profile is None:
        raise _error(
            "profile",
            "Per usare i gruppi serve un profilo personale con almeno un conto.",
            "missing_profile",
        )
    return profile


def _first_personal_account(user) -> Account | None:
    return (
        Account.objects.filter(profile=_profile(user), archived=False)
        .order_by("id")
        .first()
    )


def _group_accounts(group: Group):
    return Account.all_objects.filter(group=group, is_deleted=False)


def group_accounts_with_balances(group: Group):
    """Conti di gruppo con saldo e presenza movimenti annotati (BE-GRP-11)."""
    return _group_accounts(group).annotate(
        balance_total=Sum(
            "lines__amount",
            filter=Q(lines__transaction__is_deleted=False),
        ),
        has_movements_flag=Exists(
            Transaction.all_objects.filter(lines__account_id=OuterRef("pk"))
        ),
    )


def _annotate_group_member_count(queryset):
    return queryset.annotate(
        member_count=Count(
            "members",
            filter=Q(members__left_at__isnull=True),
        )
    )


def _get_group_account(group: Group, account_id) -> Account:
    try:
        account = _group_accounts(group).get(pk=account_id)
    except (TypeError, ValueError, Account.DoesNotExist) as exc:
        raise _error("account", "Conto di gruppo non trovato.", "not_found") from exc
    return account


def _validate_personal_account(
    user,
    account,
    *,
    field: str = "personal_account",
    message: str = "Conto personale non valido.",
) -> Account:
    """Validate a personal account used inside group operations (BE-GRP-07)."""
    profile = _profile(user)
    if (
        account is None
        or account.group_id is not None
        or account.profile_id != profile.id
        or account.archived
        or account.is_deleted
    ):
        raise _error(field, message)
    return account


def _member_personal_account(
    member: GroupMember, *, field: str = "personal_account"
) -> Account:
    """Resolve and validate a member's default personal account."""
    if member.personal_account_id is not None:
        account = Account.all_objects.filter(
            pk=member.personal_account_id
        ).first()
        return _validate_personal_account(member.user, account, field=field)
    account = _get_personal_account(member.user)
    return _validate_personal_account(member.user, account, field=field)


def _get_personal_account(user, account_id=None) -> Account:
    profile = _profile(user)
    if account_id is not None:
        try:
            account = Account.all_objects.filter(
                profile=profile, pk=account_id
            ).first()
        except (TypeError, ValueError):
            account = None
        if account is None:
            raise _error("account", "Conto personale non valido.")
        return _validate_personal_account(
            user, account, field="account"
        )
    account = (
        Account.objects.filter(profile=profile, archived=False)
        .order_by("id")
        .first()
    )
    if account is None:
        raise _error(
            "account",
            "Serve un conto personale attivo per questa operazione.",
            "missing_personal_account",
        )
    return account


def _member_for_user(group: Group, user, *, active: bool = True) -> GroupMember:
    queryset = GroupMember.objects.filter(group=group, user=user)
    if active:
        queryset = queryset.filter(left_at__isnull=True)
    member = queryset.first()
    if member is None:
        raise PermissionDenied("Non fai parte di questo gruppo.")
    return member


def get_group_for_user(user, group_id) -> tuple[Group, GroupMember]:
    try:
        group = _annotate_group_member_count(
            Group.objects.select_related("default_account", "created_by")
        ).get(pk=group_id)
    except (TypeError, ValueError, Group.DoesNotExist) as exc:
        raise _error("group", "Gruppo non trovato.", "not_found") from exc
    return group, _member_for_user(group, user)


def _require_admin(member: GroupMember) -> None:
    if member.role not in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    ):
        raise PermissionDenied("Serve un amministratore del gruppo.")


def _require_permanent_admin(member: GroupMember) -> None:
    if member.role != GroupMember.Role.PERMANENT_ADMIN:
        raise PermissionDenied("Serve l'amministratore permanente del gruppo.")


def _notify(user, group: Group, kind: str, message: str) -> None:
    if user is None:
        return
    GroupNotification.objects.create(
        user=user, group=group, kind=kind, message=message[:255]
    )


def _notify_admins(group: Group, kind: str, message: str) -> None:
    for member in group.members.filter(
        left_at__isnull=True,
        role__in=(GroupMember.Role.PERMANENT_ADMIN, GroupMember.Role.ADMIN),
    ).select_related("user"):
        _notify(member.user, group, kind, message)


def _effective_share_queryset(group: Group):
    return GroupShare.objects.filter(
        expense__group=group,
        status__in=(GroupShare.Status.ACCEPTED, GroupShare.Status.RESOLVED),
        settled_amount__lt=F("amount"),
    )


def _net_credits(group: Group) -> dict[tuple[int, int], Decimal]:
    """Outstanding credits between members, netted by pair (BE-GRP-04).

    A settlement ``from -> to`` with ``credit_amount > 0`` means ``from`` is
    the creditor and ``to`` the debtor. Opposite-direction credits cancel
    each other so a reverse settlement that brings the net to zero closes
    the position.
    """
    raw: dict[tuple[int, int], Decimal] = defaultdict(lambda: ZERO)
    for settlement in GroupSettlement.objects.filter(
        group=group, credit_amount__gt=ZERO
    ):
        if (
            settlement.from_member_id is None
            or settlement.to_member_id is None
            or settlement.from_member_id == settlement.to_member_id
        ):
            continue
        key = (settlement.from_member_id, settlement.to_member_id)
        raw[key] = money(raw[key] + settlement.credit_amount)
    pairs = {tuple(sorted(key)) for key in raw}
    result: dict[tuple[int, int], Decimal] = {}
    for first, second in pairs:
        net = money(
            raw.get((first, second), ZERO) - raw.get((second, first), ZERO)
        )
        if net > ZERO:
            result[(first, second)] = net
        elif net < ZERO:
            result[(second, first)] = -net
    return result


def _expense_party_users(expense: GroupExpense) -> list:
    """Debtor-facing counterparties of an expense: payer and creator."""
    users = []
    seen: set[int] = set()
    payer = expense.payer_member if expense.payer_member_id else None
    if payer is not None and payer.user_id and payer.user_id not in seen:
        seen.add(payer.user_id)
        users.append(payer.user)
    creator = expense.created_by if expense.created_by_id else None
    if creator is not None and creator.id not in seen:
        seen.add(creator.id)
        users.append(creator)
    return users


def _notify_expense_parties(expense: GroupExpense, kind: str, message: str) -> None:
    for user in _expense_party_users(expense):
        _notify(user, expense.group, kind, message)


def _notify_share_participants(
    share: GroupShare,
    kind: str,
    message: str,
    *,
    exclude_user_id: int | None = None,
) -> None:
    users = []
    seen: set[int] = set()
    debtor = share.debtor_member if share.debtor_member_id else None
    if debtor is not None and debtor.user_id:
        seen.add(debtor.user_id)
        users.append(debtor.user)
    for user in _expense_party_users(share.expense):
        if user.id not in seen:
            seen.add(user.id)
            users.append(user)
    for user in users:
        if exclude_user_id is not None and user.id == exclude_user_id:
            continue
        _notify(user, share.expense.group, kind, message)


def _reimbursement_committed(
    expense: GroupExpense, *, exclude_request: GroupCashRequest | None = None
) -> Decimal:
    base = GroupCashRequest.objects.filter(
        group_id=expense.group_id,
        expense=expense,
        kind=GroupCashRequest.Kind.REIMBURSEMENT,
    )
    if exclude_request is not None:
        base = base.exclude(pk=exclude_request.pk)
    active = (
        base.exclude(
            status__in=(
                GroupCashRequest.Status.REJECTED,
                GroupCashRequest.Status.CANCELLED,
            )
        ).aggregate(total=Sum("amount"))["total"]
        or ZERO
    )
    closed_paid = (
        base.filter(
            status__in=(
                GroupCashRequest.Status.REJECTED,
                GroupCashRequest.Status.CANCELLED,
            )
        ).aggregate(total=Sum("paid_amount"))["total"]
        or ZERO
    )
    return money(active + closed_paid)


def _has_open_reimbursement(expense: GroupExpense) -> bool:
    return GroupCashRequest.objects.filter(
        group_id=expense.group_id,
        expense=expense,
        kind=GroupCashRequest.Kind.REIMBURSEMENT,
        status=GroupCashRequest.Status.PENDING,
    ).exists()


def _has_linked_reimbursement(expense: GroupExpense) -> bool:
    """Reimbursements that are open or already moved money (BE-GRP-03)."""
    return GroupCashRequest.objects.filter(
        group_id=expense.group_id,
        expense=expense,
        kind=GroupCashRequest.Kind.REIMBURSEMENT,
    ).filter(
        Q(status__in=(GroupCashRequest.Status.PENDING, GroupCashRequest.Status.PAID))
        | Q(paid_amount__gt=ZERO)
    ).exists()


def _open_position_exists(member: GroupMember) -> bool:
    # BUG-075: pending/contested shares are open positions too. Letting a
    # member leave with one strands the share (the debtor can no longer
    # respond) and drops the debt from the balances.
    if (
        GroupShare.objects.filter(
            expense__group=member.group,
            status__in=(
                GroupShare.Status.PENDING,
                GroupShare.Status.CONTESTED,
                GroupShare.Status.ACCEPTED,
                GroupShare.Status.RESOLVED,
            ),
            settled_amount__lt=F("amount"),
        )
        .filter(Q(debtor_member=member) | Q(expense__payer_member=member))
        .exists()
    ):
        return True
    for (creditor, debtor), credit in _net_credits(member.group).items():
        if credit > ZERO and member.pk in (creditor, debtor):
            return True
    if GroupCashRequest.objects.filter(
        member=member, status=GroupCashRequest.Status.PENDING
    ).exists():
        return True
    return False


# --------------------------------------------------------------------------- #
# Gruppi, membri e inviti
# --------------------------------------------------------------------------- #


def create_group(user, name: str) -> Group:
    name = (name or "").strip()
    if not name or len(name) > 100:
        raise _error("name", "Indica un nome da 1 a 100 caratteri.")
    profile = _profile(user)
    if GroupMember.objects.filter(
        user=user, left_at__isnull=True
    ).count() >= MAX_GROUPS_PER_USER:
        raise _error(
            "group",
            f"Puoi appartenere a massimo {MAX_GROUPS_PER_USER} gruppi.",
            "too_many_groups",
        )
    with db_transaction.atomic():
        group = Group.objects.create(name=name, created_by=user)
        member = GroupMember.objects.create(
            group=group,
            user=user,
            role=GroupMember.Role.PERMANENT_ADMIN,
            personal_account=_first_personal_account(user),
        )
    return group


def update_group(group: Group, actor: GroupMember, data: dict) -> Group:
    _require_admin(actor)
    if "name" in data:
        name = (data.get("name") or "").strip()
        if not name or len(name) > 100:
            raise _error("name", "Indica un nome da 1 a 100 caratteri.")
        group.name = name
    if "default_account_id" in data:
        account_id = data.get("default_account_id")
        if account_id in (None, ""):
            group.default_account = None
        else:
            account = _get_group_account(group, account_id)
            if account.archived:
                raise _error("default_account_id", "Il conto è archiviato.")
            group.default_account = account
    group.save()
    return group


def delete_group(group: Group, actor: GroupMember) -> None:
    _require_permanent_admin(actor)
    if any(
        account.balance != ZERO for account in _group_accounts(group)
    ):
        raise _error(
            "group",
            "Il gruppo ha conti con saldo diverso da zero.",
            "accounts_not_zero",
        )
    if _effective_share_queryset(group).exists():
        raise _error(
            "group",
            "Ci sono quote o pareggiamenti aperti.",
            "open_positions",
        )
    if GroupShare.objects.filter(
        expense__group=group,
        status__in=(GroupShare.Status.PENDING, GroupShare.Status.CONTESTED),
    ).exists():
        raise _error("group", "Ci sono quote ancora da accettare o contestate.")
    if GroupExpense.objects.filter(
        group=group, status=GroupExpense.Status.PENDING
    ).exists():
        raise _error("group", "Ci sono spese di gruppo da approvare.")
    if GroupCashRequest.objects.filter(
        group=group, status=GroupCashRequest.Status.PENDING
    ).exists():
        raise _error("group", "Ci sono richieste di cassa in attesa.")
    if _net_credits(group):
        raise _error("group", "Ci sono crediti da pareggiare.")
    with db_transaction.atomic():
        _group_accounts(group).delete()
        group.delete()


def invite_member(group: Group, actor: GroupMember, invited_user) -> GroupInvitation:
    _require_admin(actor)
    if invited_user.id == actor.user_id:
        raise _error("user", "Sei già membro del gruppo.")
    if group.members.filter(user=invited_user, left_at__isnull=True).exists():
        raise _error("user", "L'utente è già membro del gruppo.")
    if group.members.filter(left_at__isnull=True).count() >= MAX_MEMBERS_PER_GROUP:
        raise _error(
            "group",
            f"Il gruppo ha già {MAX_MEMBERS_PER_GROUP} membri.",
            "too_many_members",
        )
    if getattr(invited_user, "finance_profile", None) is None:
        raise _error(
            "user", "L'utente non ha un profilo personale attivo."
        )
    existing = GroupInvitation.objects.filter(
        group=group,
        invited_user=invited_user,
        status=GroupInvitation.Status.PENDING,
    ).first()
    if existing is not None:
        existing.expires_at = timezone.now() + timedelta(days=INVITATION_DAYS)
        existing.save(update_fields=("expires_at",))
        return existing
    invitation = GroupInvitation.objects.create(
        group=group,
        invited_user=invited_user,
        invited_by=actor.user,
        expires_at=timezone.now() + timedelta(days=INVITATION_DAYS),
    )
    _notify(
        invited_user,
        group,
        "group_invitation",
        f"Invito al gruppo «{group.name}».",
    )
    return invitation


def accept_invitation(user, invitation_id, personal_account_id=None) -> GroupMember:
    try:
        invitation = GroupInvitation.objects.select_related("group").get(
            pk=invitation_id, invited_user=user
        )
    except (TypeError, ValueError, GroupInvitation.DoesNotExist) as exc:
        raise _error("invitation", "Invito non trovato.", "not_found") from exc
    if invitation.status != GroupInvitation.Status.PENDING:
        raise _error("invitation", "L'invito non è più valido.")
    if invitation.expires_at < timezone.now():
        invitation.status = GroupInvitation.Status.EXPIRED
        invitation.responded_at = timezone.now()
        invitation.save(update_fields=("status", "responded_at"))
        raise _error("invitation", "L'invito è scaduto.")
    profile = _profile(user)
    existing_member = GroupMember.objects.filter(
        group=invitation.group, user=user
    ).first()
    if (
        invitation.group.members.filter(left_at__isnull=True).count()
        >= MAX_MEMBERS_PER_GROUP
        and (existing_member is None or existing_member.left_at is not None)
    ):
        raise _error(
            "group",
            f"Il gruppo ha già {MAX_MEMBERS_PER_GROUP} membri.",
            "too_many_members",
        )
    account_id = personal_account_id
    if account_id is not None:
        try:
            account = Account.all_objects.filter(
                profile=profile, pk=account_id
            ).first()
        except (TypeError, ValueError):
            account = None
        if account is None:
            raise _error("personal_account", "Conto personale non valido.")
        _validate_personal_account(user, account, field="personal_account")
    else:
        account = _first_personal_account(user)
    if account is None:
        raise _error(
            "personal_account",
            "Crea un conto personale prima di entrare nel gruppo.",
            "missing_personal_account",
        )
    with db_transaction.atomic():
        member = GroupMember.objects.filter(
            group=invitation.group, user=user
        ).first()
        if member is None:
            member = GroupMember.objects.create(
                group=invitation.group,
                user=user,
                role=GroupMember.Role.USER,
                personal_account=account,
            )
        else:
            member.left_at = None
            member.role = GroupMember.Role.USER
            member.personal_account = account
            member.save(
                update_fields=("left_at", "role", "personal_account")
            )
        invitation.status = GroupInvitation.Status.ACCEPTED
        invitation.responded_at = timezone.now()
        invitation.save(update_fields=("status", "responded_at"))
        _notify_admins(
            invitation.group,
            "group_member_joined",
            f"{user.get_full_name() or user.username} è entrato nel gruppo.",
        )
    return member


def decline_invitation(user, invitation_id) -> GroupInvitation:
    try:
        invitation = GroupInvitation.objects.get(
            pk=invitation_id,
            invited_user=user,
            status=GroupInvitation.Status.PENDING,
        )
    except (TypeError, ValueError, GroupInvitation.DoesNotExist) as exc:
        raise _error("invitation", "Invito non trovato.", "not_found") from exc
    invitation.status = GroupInvitation.Status.DECLINED
    invitation.responded_at = timezone.now()
    invitation.save(update_fields=("status", "responded_at"))
    return invitation


def revoke_invitation(group: Group, actor: GroupMember, invitation_id) -> None:
    _require_admin(actor)
    try:
        invitation = GroupInvitation.objects.get(
            pk=invitation_id,
            group=group,
            status=GroupInvitation.Status.PENDING,
        )
    except (TypeError, ValueError, GroupInvitation.DoesNotExist) as exc:
        raise _error("invitation", "Invito non trovato.", "not_found") from exc
    invitation.status = GroupInvitation.Status.REVOKED
    invitation.responded_at = timezone.now()
    invitation.save(update_fields=("status", "responded_at"))


def update_member(group: Group, actor: GroupMember, target: GroupMember, data: dict) -> GroupMember:
    if target.role == GroupMember.Role.PERMANENT_ADMIN:
        raise _error("member", "L'admin permanente si cambia con il trasferimento del ruolo.")
    if "role" in data:
        _require_permanent_admin(actor)
        role = data.get("role")
        if role not in (GroupMember.Role.ADMIN, GroupMember.Role.USER):
            raise _error("role", "Ruolo non valido.")
        target.role = role
    if "personal_account_id" in data:
        if actor.pk != target.pk:
            _require_permanent_admin(actor)
        account_id = data.get("personal_account_id")
        if account_id in (None, ""):
            target.personal_account = None
        else:
            try:
                account = Account.all_objects.filter(pk=account_id).first()
            except (TypeError, ValueError):
                account = None
            _validate_personal_account(
                target.user, account, field="personal_account"
            )
            target.personal_account = account
    target.save()
    return target


def transfer_permanent_admin(
    group: Group, actor: GroupMember, target: GroupMember
) -> None:
    _require_permanent_admin(actor)
    if target.pk == actor.pk:
        raise _error("member", "Sei già l'admin permanente.")
    if not target.is_active:
        raise _error("member", "Il membro non è attivo.")
    with db_transaction.atomic():
        actor.role = GroupMember.Role.ADMIN
        actor.save(update_fields=("role",))
        target.role = GroupMember.Role.PERMANENT_ADMIN
        target.save(update_fields=("role",))
    _notify(
        target.user,
        group,
        "group_role",
        f"Sei il nuovo admin permanente del gruppo «{group.name}».",
    )


def remove_member(group: Group, actor: GroupMember, target: GroupMember) -> None:
    if not target.is_active:
        raise _error("member", "Il membro non è attivo.")
    if target.role == GroupMember.Role.PERMANENT_ADMIN:
        raise _error("member", "L'admin permanente non si può rimuovere.")
    if target.role == GroupMember.Role.ADMIN:
        _require_permanent_admin(actor)
    else:
        _require_admin(actor)
    if _open_position_exists(target):
        raise _error(
            "member",
            "Il membro ha quote o pareggiamenti aperti.",
            "open_positions",
        )
    target.left_at = timezone.now()
    target.save(update_fields=("left_at",))
    _notify(
        target.user,
        group,
        "group_member_removed",
        f"Sei stato rimosso dal gruppo «{group.name}».",
    )


def leave_group(group: Group, member: GroupMember) -> None:
    if member.role == GroupMember.Role.PERMANENT_ADMIN:
        raise _error(
            "member",
            "Trasferisci prima il ruolo di admin permanente.",
            "permanent_admin",
        )
    if _open_position_exists(member):
        raise _error(
            "member",
            "Hai quote o pareggiamenti aperti.",
            "open_positions",
        )
    member.left_at = timezone.now()
    member.save(update_fields=("left_at",))


# --------------------------------------------------------------------------- #
# Conti di gruppo e movimenti di cassa
# --------------------------------------------------------------------------- #


def create_group_account(
    group: Group,
    actor: GroupMember,
    *,
    name: str,
    type_: str = Account.Type.OTHER,
    color: str = "",
) -> Account:
    _require_admin(actor)
    name = (name or "").strip()
    if not name or len(name) > 100:
        raise _error("name", "Indica un nome da 1 a 100 caratteri.")
    if type_ not in Account.Type.values:
        raise _error("type", "Tipo di conto non valido.")
    if color and color not in allowed_account_colors(type_):
        raise _error("color", "Colore non valido per questo tipo di conto.")
    if _group_accounts(group).count() >= MAX_ACCOUNTS_PER_GROUP:
        raise _error(
            "account",
            f"Il gruppo ha già {MAX_ACCOUNTS_PER_GROUP} conti.",
            "too_many_accounts",
        )
    account = Account.all_objects.create(
        profile=None,
        group=group,
        name=name,
        type=type_,
        color=color,
        initial_balance=ZERO,
    )
    if group.default_account_id is None:
        group.default_account = account
        group.save(update_fields=("default_account",))
    return account


def update_group_account(
    group: Group, actor: GroupMember, account: Account, data: dict
) -> Account:
    _require_admin(actor)
    if "name" in data:
        name = (data.get("name") or "").strip()
        if not name or len(name) > 100:
            raise _error("name", "Indica un nome da 1 a 100 caratteri.")
        account.name = name
    if "type" in data:
        if data["type"] not in Account.Type.values:
            raise _error("type", "Tipo di conto non valido.")
        account.type = data["type"]
    if "color" in data:
        account.color = data.get("color") or ""
    if account.color and account.color not in allowed_account_colors(account.type):
        raise _error("color", "Colore non valido per questo tipo di conto.")
    if "archived" in data:
        archived = bool(data["archived"])
        if archived and group.default_account_id == account.id:
            replacement = _group_accounts(group).exclude(
                pk=account.id
            ).filter(archived=False).first()
            if replacement is None:
                raise _error(
                    "archived",
                    "Non puoi archiviare il conto predefinito senza un altro conto attivo.",
                )
            group.default_account = replacement
            group.save(update_fields=("default_account",))
        account.archived = archived
    account.save()
    return account


def delete_group_account(group: Group, actor: GroupMember, account: Account) -> None:
    _require_admin(actor)
    if Transaction.all_objects.filter(lines__account=account).exists():
        raise _error(
            "account",
            "Il conto ha movimenti: puoi solo archiviarlo.",
            "has_movements",
        )
    if group.default_account_id == account.id:
        group.default_account = None
        group.save(update_fields=("default_account",))
    account.delete()


def _create_personal_movement(
    user,
    *,
    kind: str,
    amount: Decimal,
    day: date,
    description: str,
    account: Account,
    signed: Decimal | None = None,
    group_reference: Group | None = None,
) -> Transaction:
    profile = _profile(user)
    amount = money(amount)
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    signed = -amount if signed is None else money(signed)
    # Callers lock the involved accounts at the start of their atomic block
    # (BUG-074 / BE-GRP-09) before checking balances.
    assert_accounts_non_negative([(account, signed, day)])
    movement = Transaction.objects.create(
        profile=profile,
        group_reference=group_reference,
        kind=kind,
        date=day,
        time=current_local_time(),
        description=description[:255],
        amount=amount,
    )
    Line.objects.create(
        transaction=movement,
        account=account,
        amount=signed,
        role=Line.Role.PRINCIPAL,
    )
    return movement


def _create_group_movement(
    group: Group,
    *,
    kind: str,
    amount: Decimal,
    day: date,
    description: str,
    lines: list[tuple[Account, Decimal]],
) -> Transaction:
    amount = money(amount)
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    proposed = [(account, signed, day) for account, signed in lines if signed < ZERO]
    if proposed:
        assert_accounts_non_negative(proposed)
    movement = Transaction.all_objects.create(
        profile=None,
        group=group,
        kind=kind,
        date=day,
        time=current_local_time(),
        description=description[:255],
        amount=amount,
    )
    for account, signed in lines:
        Line.objects.create(
            transaction=movement,
            account=account,
            amount=money(signed),
            role=Line.Role.PRINCIPAL,
        )
    return movement


def topup_group_account(
    group: Group,
    member: GroupMember,
    account: Account,
    *,
    amount,
    day: date,
    description: str = "",
    personal_account: Account | None = None,
) -> dict:
    if account.archived:
        raise _error("account", "Il conto di gruppo è archiviato.")
    if personal_account is not None:
        personal = _validate_personal_account(
            member.user, personal_account, field="personal_account"
        )
    else:
        personal = _member_personal_account(
            member, field="personal_account"
        )
    amount = money(amount)
    with db_transaction.atomic():
        # BE-GRP-09: lock every involved account once, in pk order, before
        # touching either legs of the topup.
        lock_container_rows(accounts=[personal, account])
        personal_movement = _create_personal_movement(
            member.user,
            kind=Transaction.Kind.EXPENSE,
            amount=amount,
            day=day,
            description=description or f"Ricarica gruppo {group.name}",
            account=personal,
            signed=-amount,
            group_reference=group,
        )
        _create_group_movement(
            group,
            kind=Transaction.Kind.GROUP_TOPUP,
            amount=amount,
            day=day,
            description=description or f"Ricarica da {member.display_name}",
            lines=[(account, amount)],
        )
        _notify_admins(
            group,
            "group_topup",
            f"{member.display_name} ha ricaricato {account.name}.",
        )
    return {"transaction": personal_movement, "account": account}


def transfer_group_accounts(
    group: Group,
    actor: GroupMember,
    from_account: Account,
    to_account: Account,
    *,
    amount,
    day: date,
    description: str = "",
) -> Transaction:
    _require_admin(actor)
    if from_account.pk == to_account.pk:
        raise _error("to_account", "Origine e destinazione devono essere diverse.")
    if from_account.archived or to_account.archived:
        raise _error("account", "I conti devono essere attivi.")
    amount = money(amount)
    with db_transaction.atomic():
        lock_container_rows(accounts=[from_account, to_account])
        movement = _create_group_movement(
            group,
            kind=Transaction.Kind.GROUP_TRANSFER,
            amount=amount,
            day=day,
            description=description or "Trasferimento interno gruppo",
            lines=[(from_account, -amount), (to_account, amount)],
        )
    return movement


# --------------------------------------------------------------------------- #
# Spese e quote
# --------------------------------------------------------------------------- #


def _parse_share_specs(
    amount: Decimal, payer: GroupMember, specs: list[dict] | None
) -> list[tuple[GroupMember, Decimal]]:
    if not specs:
        return []
    amount = money(amount)
    resolved: list[tuple[GroupMember, Decimal, str]] = []
    seen: set[int] = set()
    equal_count = 0
    for spec in specs:
        member_id = spec.get("member_id")
        try:
            member = GroupMember.objects.get(
                pk=member_id,
                group=payer.group,
                left_at__isnull=True,
            )
        except (TypeError, ValueError, GroupMember.DoesNotExist) as exc:
            raise _error("shares", "Membro della quota non trovato.") from exc
        if member.pk == payer.pk:
            raise _error(
                "shares",
                "Il pagatore non può avere una quota verso se stesso: la parte "
                "non assegnata resta a suo carico.",
            )
        if member.pk in seen:
            raise _error("shares", "Membro ripetuto nelle quote.")
        seen.add(member.pk)
        mode = spec.get("mode") or "fixed"
        value = spec.get("value")
        if mode == "equal":
            equal_count += 1
            resolved.append((member, ZERO, mode))
            continue
        if mode == "percent":
            try:
                percent = Decimal(str(value))
            except (InvalidOperation, TypeError, ValueError) as exc:
                raise _error("shares", "Percentuale non valida.") from exc
            if percent <= ZERO or percent > Decimal("100"):
                raise _error("shares", "La percentuale deve essere tra 0 e 100.")
            resolved.append((member, money(amount * percent / Decimal("100")), mode))
            continue
        if mode != "fixed":
            raise _error("shares", "Modalità della quota non valida.")
        try:
            fixed = money(value)
        except (InvalidOperation, TypeError, ValueError) as exc:
            raise _error("shares", "Importo della quota non valido.") from exc
        if fixed <= ZERO:
            raise _error("shares", "La quota deve essere maggiore di zero.")
        resolved.append((member, fixed, mode))

    excess = ZERO
    if equal_count:
        base = money(amount / equal_count)
        updated = []
        for member, share, mode in resolved:
            if mode == "equal":
                updated.append((member, base, mode))
            else:
                updated.append((member, share, mode))
        resolved = updated
        # Correggi i centesimi: riduci solo le quote equalitarie, senza
        # alterare fixed/percent. Se l'eccesso resta, l'operazione è invalida.
        total = sum((share for _member, share, _mode in resolved), ZERO)
        if total > amount:
            excess = money(total - amount)
            for index in range(len(resolved) - 1, -1, -1):
                member, share, mode = resolved[index]
                if mode != "equal":
                    continue
                reduce = min(share - MONEY, excess)
                if reduce <= ZERO:
                    continue
                resolved[index] = (member, money(share - reduce), mode)
                excess = money(excess - reduce)
                if excess <= ZERO:
                    break
        if excess > ZERO:
            raise _error("shares", "Le quote superano l'importo della spesa.")

    shares = [(member, share) for member, share, _mode in resolved if share > ZERO]
    total = sum((share for _member, share in shares), ZERO)
    if total > amount:
        raise _error("shares", "Le quote superano l'importo della spesa.")
    return shares


def create_group_expense(
    group: Group,
    member: GroupMember,
    *,
    source: str,
    amount,
    day: date,
    description: str = "",
    account: Account | None = None,
    shares: list[dict] | None = None,
) -> GroupExpense:
    amount = money(amount)
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    if source not in GroupExpense.Source.values:
        raise _error("source", "Fonte della spesa non valida.")
    if source == GroupExpense.Source.GROUP and shares:
        raise _error(
            "shares", "Le spese da conto di gruppo non generano quote."
        )
    if source == GroupExpense.Source.PERSONAL:
        if account is not None:
            personal = _validate_personal_account(
                member.user, account, field="account"
            )
        else:
            personal = _member_personal_account(member, field="account")
        parsed_shares = _parse_share_specs(amount, member, shares)
        open_shares = GroupShare.objects.filter(
            expense__group=group,
            status__in=(
                GroupShare.Status.PENDING,
                GroupShare.Status.ACCEPTED,
                GroupShare.Status.CONTESTED,
            ),
            settled_amount__lt=F("amount"),
        ).count()
        if open_shares + len(parsed_shares) > MAX_OPEN_SHARES:
            raise _error(
                "shares",
                f"Il gruppo ha già {MAX_OPEN_SHARES} quote aperte.",
                "too_many_open_shares",
            )
        with db_transaction.atomic():
            lock_container_rows(accounts=[personal])
            movement = _create_personal_movement(
                member.user,
                kind=Transaction.Kind.EXPENSE,
                amount=amount,
                day=day,
                description=description or "Spesa di gruppo",
                account=personal,
                signed=-amount,
                group_reference=group,
            )
            expense = GroupExpense.objects.create(
                group=group,
                source=source,
                payer_member=member,
                payer_name=member.display_name,
                account=personal,
                account_name=personal.name,
                amount=amount,
                date=day,
                description=description,
                created_by=member.user,
                personal_transaction=movement,
                status=GroupExpense.Status.APPROVED,
            )
            for debtor, share in parsed_shares:
                GroupShare.objects.create(
                    expense=expense,
                    debtor_member=debtor,
                    debtor_name=debtor.display_name,
                    amount=share,
                )
                _notify(
                    debtor.user,
                    group,
                    "group_share",
                    f"Nuova quota di {share:.2f} per «{expense.description or 'Spesa di gruppo'}».",
                )
        return expense

    group_account = account or group.default_account
    if group_account is None:
        raise _error("account", "Scegli un conto di gruppo.")
    if group_account.group_id != group.id:
        raise _error("account", "Il conto non appartiene al gruppo.")
    if group_account.archived:
        raise _error("account", "Il conto di gruppo è archiviato.")
    is_admin = member.role in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    )
    with db_transaction.atomic():
        lock_container_rows(accounts=[group_account])
        expense = GroupExpense.objects.create(
            group=group,
            source=source,
            payer_member=member,
            payer_name=group_account.name,
            account=group_account,
            account_name=group_account.name,
            amount=amount,
            date=day,
            description=description,
            created_by=member.user,
            status=(
                GroupExpense.Status.APPROVED
                if is_admin
                else GroupExpense.Status.PENDING
            ),
            approved_by=member.user if is_admin else None,
            approved_at=timezone.now() if is_admin else None,
        )
        if is_admin:
            expense.group_transaction = _create_group_movement(
                group,
                kind=Transaction.Kind.GROUP_EXPENSE,
                amount=amount,
                day=day,
                description=description or "Spesa di gruppo",
                lines=[(group_account, -amount)],
            )
            expense.save(update_fields=("group_transaction",))
        else:
            _notify_admins(
                group,
                "group_expense_pending",
                f"Spesa di gruppo da approvare: {amount:.2f}.",
            )
    return expense


def approve_group_expense(
    expense: GroupExpense, actor: GroupMember
) -> GroupExpense:
    _require_admin(actor)
    if expense.source != GroupExpense.Source.GROUP:
        raise _error("expense", "Solo le spese da conto di gruppo richiedono approvazione.")
    if expense.status == GroupExpense.Status.APPROVED:
        return expense
    if expense.status == GroupExpense.Status.REJECTED:
        raise _error("expense", "La spesa è stata rifiutata.")
    with db_transaction.atomic():
        account = (
            Account.all_objects.filter(pk=expense.account_id).first()
            if expense.account_id
            else None
        )
        lock_container_rows(accounts=[account])
        # BUG-075: serialize concurrent approvals on the expense row so
        # the group movement is created exactly once.
        locked = GroupExpense.objects.select_for_update().select_related(
            "account"
        ).get(pk=expense.pk)
        if locked.status == GroupExpense.Status.APPROVED:
            return locked
        if locked.status == GroupExpense.Status.REJECTED:
            raise _error("expense", "La spesa è stata rifiutata.")
        expense = locked
        account = locked.account
        if account is None or account.archived:
            raise _error("account", "Il conto di gruppo non è disponibile.")
        expense.group_transaction = _create_group_movement(
            expense.group,
            kind=Transaction.Kind.GROUP_EXPENSE,
            amount=expense.amount,
            day=expense.date,
            description=expense.description or "Spesa di gruppo",
            lines=[(account, -expense.amount)],
        )
        expense.status = GroupExpense.Status.APPROVED
        expense.approved_by = actor.user
        expense.approved_at = timezone.now()
        expense.save(
            update_fields=(
                "group_transaction",
                "status",
                "approved_by",
                "approved_at",
                "updated_at",
            )
        )
    _notify_expense_parties(
        expense,
        "group_expense_approved",
        f"Spesa di gruppo approvata: {expense.amount:.2f}.",
    )
    return expense


def reject_group_expense(
    expense: GroupExpense, actor: GroupMember, note: str = ""
) -> GroupExpense:
    """Admin rejection of a pending group-account expense (BE-GRP-12)."""
    _require_admin(actor)
    if expense.source != GroupExpense.Source.GROUP:
        raise _error(
            "expense",
            "Solo le spese da conto di gruppo richiedono approvazione.",
        )
    if expense.status == GroupExpense.Status.REJECTED:
        return expense
    if expense.status == GroupExpense.Status.APPROVED:
        raise _error("expense", "La spesa è già stata approvata.")
    with db_transaction.atomic():
        account = (
            Account.all_objects.filter(pk=expense.account_id).first()
            if expense.account_id
            else None
        )
        lock_container_rows(accounts=[account])
        locked = GroupExpense.objects.select_for_update().get(pk=expense.pk)
        if locked.status == GroupExpense.Status.REJECTED:
            return locked
        if locked.status == GroupExpense.Status.APPROVED:
            raise _error("expense", "La spesa è già stata approvata.")
        expense = locked
        expense.status = GroupExpense.Status.REJECTED
        expense.approved_by = actor.user
        expense.approved_at = timezone.now()
        update_fields = ["status", "approved_by", "approved_at", "updated_at"]
        if note:
            expense.description = (
                (expense.description + " " + note).strip()[:255]
            )
            update_fields.append("description")
        expense.save(update_fields=update_fields)
    _notify_expense_parties(
        expense,
        "group_expense_rejected",
        f"Spesa di gruppo rifiutata: {expense.amount:.2f}.",
    )
    return expense


def update_group_expense(
    expense: GroupExpense, actor: GroupMember, data: dict
) -> GroupExpense:
    if expense.locked_at is not None:
        raise _error(
            "expense",
            "La spesa è bloccata dal primo pareggiamento.",
            "locked",
        )
    if actor.pk not in (expense.payer_member_id,) and actor.role not in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    ):
        raise _error("expense", "Non puoi modificare questa spesa.")
    shares_supplied = "shares" in data
    if (
        expense.source == GroupExpense.Source.GROUP
        and shares_supplied
        and data.get("shares")
    ):
        raise _error(
            "shares", "Le spese da conto di gruppo non generano quote."
        )
    amount = money(data.get("amount", expense.amount))
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    day = data.get("date", expense.date)
    description = data.get("description", expense.description)
    account = (
        Account.all_objects.filter(pk=expense.account_id).first()
        if expense.account_id
        else None
    )
    with db_transaction.atomic():
        # BE-GRP-05: lock the account(s) in pk order and then the expense row,
        # re-checking lock/status/permissions inside the transaction.
        lock_container_rows(accounts=[account])
        locked = GroupExpense.objects.select_for_update().select_related(
            "payer_member__user", "account", "created_by"
        ).get(pk=expense.pk)
        if locked.locked_at is not None:
            raise _error(
                "expense",
                "La spesa è bloccata dal primo pareggiamento.",
                "locked",
            )
        if actor.pk not in (locked.payer_member_id,) and actor.role not in (
            GroupMember.Role.PERMANENT_ADMIN,
            GroupMember.Role.ADMIN,
        ):
            raise _error("expense", "Non puoi modificare questa spesa.")
        if (
            locked.source == GroupExpense.Source.GROUP
            and shares_supplied
            and data.get("shares")
        ):
            raise _error(
                "shares", "Le spese da conto di gruppo non generano quote."
            )
        expense = locked
        account = expense.account
        if expense.source == GroupExpense.Source.PERSONAL:
            if _has_open_reimbursement(expense):
                raise _error(
                    "expense",
                    "Ci sono rimborsi in attesa collegati alla spesa.",
                    "open_reimbursement",
                )
            if _reimbursement_committed(expense) > amount:
                raise _error(
                    "amount",
                    "L'importo è inferiore ai rimborsi già registrati.",
                )
            parsed = None
            if shares_supplied:
                parsed = _parse_share_specs(
                    amount, expense.payer_member, data.get("shares")
                )
                open_other = GroupShare.objects.filter(
                    expense__group=expense.group,
                    status__in=(
                        GroupShare.Status.PENDING,
                        GroupShare.Status.ACCEPTED,
                        GroupShare.Status.CONTESTED,
                    ),
                    settled_amount__lt=F("amount"),
                ).exclude(expense=expense).count()
                if open_other + len(parsed) > MAX_OPEN_SHARES:
                    raise _error(
                        "shares",
                        f"Il gruppo ha già {MAX_OPEN_SHARES} quote aperte.",
                        "too_many_open_shares",
                    )
            if expense.personal_transaction is not None:
                movement = expense.personal_transaction
                if account is not None:
                    assert_accounts_non_negative(
                        [(account, expense.amount - amount, day)],
                        exclude_transaction=movement,
                    )
                movement.amount = amount
                movement.date = day
                movement.description = (description or "Spesa di gruppo")[:255]
                movement.save(update_fields=("amount", "date", "description", "updated_at"))
                for line in movement.lines.all():
                    line.amount = -amount
                    line.save(update_fields=("amount",))
            notice = f"«{description or 'Spesa di gruppo'}»"
            if shares_supplied:
                expense.shares.all().delete()
                for debtor, share in parsed or []:
                    GroupShare.objects.create(
                        expense=expense,
                        debtor_member=debtor,
                        debtor_name=debtor.display_name,
                        amount=share,
                    )
                    _notify(
                        debtor.user,
                        expense.group,
                        "group_share",
                        f"Spesa modificata: nuova quota di {share:.2f} per {notice}.",
                    )
            else:
                existing_shares = list(expense.shares.all())
                total = sum(
                    (
                        share.amount
                        for share in existing_shares
                        if share.status != GroupShare.Status.CANCELLED
                    ),
                    ZERO,
                )
                if total > amount:
                    raise _error(
                        "amount",
                        "L'importo è inferiore alla somma delle quote esistenti.",
                    )
                for share in existing_shares:
                    if share.status in (
                        GroupShare.Status.ACCEPTED,
                        GroupShare.Status.RESOLVED,
                    ):
                        share.status = GroupShare.Status.PENDING
                        share.responded_at = None
                        share.response_note = ""
                        share.resolution = ""
                        share.resolved_by = None
                        share.resolved_at = None
                        share.save(
                            update_fields=(
                                "status",
                                "responded_at",
                                "response_note",
                                "resolution",
                                "resolved_by",
                                "resolved_at",
                            )
                        )
                    if share.status == GroupShare.Status.CANCELLED:
                        continue
                    debtor = share.debtor_member if share.debtor_member_id else None
                    if debtor is not None:
                        _notify(
                            debtor.user,
                            expense.group,
                            "group_share",
                            f"Spesa modificata: la quota di {share.amount:.2f} "
                            f"per {notice} è in attesa di conferma.",
                        )
        else:
            if expense.status == GroupExpense.Status.REJECTED:
                raise _error("expense", "La spesa è stata rifiutata.")
            if expense.status == GroupExpense.Status.APPROVED:
                if expense.group_transaction is not None:
                    movement = expense.group_transaction
                    if account is not None:
                        assert_accounts_non_negative(
                            [(account, expense.amount - amount, day)],
                            exclude_transaction=movement,
                        )
                    movement.amount = amount
                    movement.date = day
                    movement.description = (description or "Spesa di gruppo")[:255]
                    movement.save(
                        update_fields=("amount", "date", "description", "updated_at")
                    )
                    for line in movement.lines.all():
                        line.amount = -amount
                        line.save(update_fields=("amount",))
        expense.amount = amount
        expense.date = day
        expense.description = description
        expense.save(
            update_fields=("amount", "date", "description", "updated_at")
        )
    return expense


def delete_group_expense(expense: GroupExpense, actor: GroupMember) -> None:
    if expense.locked_at is not None:
        raise _error("expense", "La spesa è bloccata dal primo pareggiamento.")
    if actor.pk not in (expense.payer_member_id,) and actor.role not in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    ):
        raise _error("expense", "Non puoi eliminare questa spesa.")
    account = (
        Account.all_objects.filter(pk=expense.account_id).first()
        if expense.account_id
        else None
    )
    with db_transaction.atomic():
        lock_container_rows(accounts=[account])
        locked = GroupExpense.objects.select_for_update().get(pk=expense.pk)
        if locked.locked_at is not None:
            raise _error("expense", "La spesa è bloccata dal primo pareggiamento.")
        if actor.pk not in (locked.payer_member_id,) and actor.role not in (
            GroupMember.Role.PERMANENT_ADMIN,
            GroupMember.Role.ADMIN,
        ):
            raise _error("expense", "Non puoi eliminare questa spesa.")
        if _has_linked_reimbursement(locked):
            raise _error(
                "expense",
                "La spesa ha rimborsi collegati e non può essere eliminata.",
                "linked_reimbursement",
            )
        expense = locked
        if expense.personal_transaction is not None:
            expense.personal_transaction.delete()
        if expense.group_transaction is not None:
            expense.group_transaction.delete()
        expense.delete()


def respond_share(
    share: GroupShare, actor: GroupMember, status: str, note: str = ""
) -> GroupShare:
    if share.status != GroupShare.Status.PENDING:
        raise _error("share", "La quota non è più in attesa.")
    if share.debtor_member_id != actor.pk:
        raise _error("share", "Solo il debitore può rispondere.")
    if status not in (
        GroupShare.Status.ACCEPTED,
        GroupShare.Status.REJECTED,
        GroupShare.Status.CONTESTED,
    ):
        raise _error("status", "Risposta non valida.")
    # REQ-GRP-10: a rejected share stays contested and is decided by an admin.
    resolved_status = (
        GroupShare.Status.CONTESTED
        if status == GroupShare.Status.REJECTED
        else status
    )
    share.status = resolved_status
    share.response_note = (note or "")[:255]
    share.responded_at = timezone.now()
    share.save(update_fields=("status", "response_note", "responded_at"))
    if resolved_status == GroupShare.Status.ACCEPTED:
        message = "Quota accettata dal debitore."
    else:
        message = "Quota contestata dal debitore: in attesa di decisione dell'admin."
    _notify_share_participants(
        share,
        "group_share_response",
        message,
        exclude_user_id=actor.user_id,
    )
    return share


def resolve_share(
    share: GroupShare,
    actor: GroupMember,
    resolution: str,
    *,
    amount=None,
    note: str = "",
) -> GroupShare:
    _require_admin(actor)
    if share.status != GroupShare.Status.CONTESTED:
        raise _error("share", "La quota non è contestata.")
    if resolution not in GroupShare.Resolution.values:
        raise _error("resolution", "Decisione non valida.")
    if resolution == GroupShare.Resolution.REDUCE:
        try:
            new_amount = money(amount)
        except (InvalidOperation, TypeError, ValueError) as exc:
            raise _error("amount", "Importo non valido.") from exc
        if new_amount <= ZERO or new_amount >= share.amount:
            raise _error("amount", "L'importo ridotto deve essere minore della quota.")
        share.amount = new_amount
        share.status = GroupShare.Status.RESOLVED
        message = (
            f"Quota contestata ridotta dall'admin a {new_amount:.2f}."
        )
    elif resolution == GroupShare.Resolution.ACCEPT:
        share.status = GroupShare.Status.RESOLVED
        message = (
            f"Quota contestata accettata dall'admin: {share.amount:.2f}."
        )
    else:
        share.status = GroupShare.Status.CANCELLED
        message = "Quota contestata annullata dall'admin."
    share.resolution = resolution
    share.response_note = (note or share.response_note)[:255]
    share.resolved_by = actor.user
    share.resolved_at = timezone.now()
    share.save(
        update_fields=(
            "amount",
            "status",
            "resolution",
            "response_note",
            "resolved_by",
            "resolved_at",
        )
    )
    _notify_share_participants(
        share, "group_share_resolved", message
    )
    return share


# --------------------------------------------------------------------------- #
# Saldi e pareggiamenti
# --------------------------------------------------------------------------- #


def is_group_linked(transaction: Transaction) -> bool:
    """True se il movimento personale è collegato a un flusso di gruppo."""
    if transaction.group_id is not None or transaction.group_reference_id is not None:
        return True
    if GroupExpense.objects.filter(
        Q(personal_transaction=transaction) | Q(group_transaction=transaction)
    ).exists():
        return True
    if GroupSettlement.objects.filter(
        Q(personal_transaction_out=transaction)
        | Q(personal_transaction_in=transaction)
    ).exists():
        return True
    return GroupCashRequest.objects.filter(
        Q(personal_transaction=transaction) | Q(group_transaction=transaction)
    ).exists()


def group_balances(group: Group, accounts=None) -> dict:
    members = list(
        GroupMember.objects.filter(group=group, left_at__isnull=True).select_related(
            "user"
        )
    )
    member_ids = {member.pk for member in members}
    owed_to = defaultdict(lambda: ZERO)
    owes = defaultdict(lambda: ZERO)
    pairwise: dict[tuple[int, int], Decimal] = defaultdict(lambda: ZERO)
    for share in _effective_share_queryset(group).select_related(
        "debtor_member", "expense__payer_member"
    ):
        if share.debtor_member_id not in member_ids:
            continue
        payer_id = share.expense.payer_member_id
        if payer_id not in member_ids or payer_id == share.debtor_member_id:
            continue
        owed_to[payer_id] = money(owed_to[payer_id] + share.remaining)
        owes[share.debtor_member_id] = money(
            owes[share.debtor_member_id] + share.remaining
        )
        pairwise[(share.debtor_member_id, payer_id)] = money(
            pairwise[(share.debtor_member_id, payer_id)] + share.remaining
        )
    credits_out = defaultdict(lambda: ZERO)
    credits_in = defaultdict(lambda: ZERO)
    for (creditor, debtor), credit in _net_credits(group).items():
        if creditor in member_ids:
            credits_out[creditor] = money(credits_out[creditor] + credit)
        if debtor in member_ids:
            credits_in[debtor] = money(credits_in[debtor] + credit)
    rows = []
    for member in members:
        net = money(
            owed_to[member.pk]
            - owes[member.pk]
            + credits_out[member.pk]
            - credits_in[member.pk]
        )
        rows.append(
            {
                "member_id": member.pk,
                "display_name": member.display_name,
                "user_id": member.user_id,
                "owed_to_me": _fmt(owed_to[member.pk]),
                "i_owe": _fmt(owes[member.pk]),
                "net": _fmt(net),
                "credit": _fmt(credits_out[member.pk] - credits_in[member.pk]),
            }
        )
    pairwise_rows = [
        {
            "debtor_member_id": debtor,
            "payer_member_id": payer,
            "amount": _fmt(amount),
        }
        for (debtor, payer), amount in pairwise.items()
        if amount > ZERO
    ]
    if accounts is None:
        group_accounts = list(group_accounts_with_balances(group))
        annotated_balances = True
    else:
        group_accounts = list(accounts)
        annotated_balances = all(
            hasattr(account, "balance_total") for account in group_accounts
        )
    account_rows = []
    total = ZERO
    for account in group_accounts:
        if annotated_balances:
            value = account.balance_total
            balance = ZERO if value is None else value
        else:
            balance = account.balance
        total += balance
        account_rows.append(
            {
                "id": account.id,
                "name": account.name,
                "archived": account.archived,
                "balance": _fmt(balance),
            }
        )
    return {
        "members": rows,
        "pairwise": pairwise_rows,
        "accounts": account_rows,
        "total": _fmt(total),
    }


def create_settlement(
    group: Group,
    actor: GroupMember,
    *,
    from_member: GroupMember,
    to_member: GroupMember,
    amount,
    day: date,
    note: str = "",
    from_account: Account | None = None,
    to_account: Account | None = None,
) -> GroupSettlement:
    if actor.pk not in (from_member.pk,) and actor.role not in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    ):
        raise _error("settlement", "Non puoi registrare questo pareggiamento.")
    if from_member.pk == to_member.pk:
        raise _error("settlement", "I membri devono essere diversi.")
    if not from_member.is_active or not to_member.is_active:
        raise _error("settlement", "I membri devono essere attivi.")
    amount = money(amount)
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    if from_account is not None:
        from_account = _validate_personal_account(
            from_member.user,
            from_account,
            field="from_account",
            message="Conto di partenza non valido.",
        )
    else:
        from_account = _member_personal_account(
            from_member, field="from_account"
        )
    if to_account is not None:
        to_account = _validate_personal_account(
            to_member.user,
            to_account,
            field="to_account",
            message="Conto di arrivo non valido.",
        )
    else:
        to_account = _member_personal_account(
            to_member, field="to_account"
        )
    remaining = amount
    allocated = ZERO
    with db_transaction.atomic():
        # BE-GRP-09: lock both involved accounts in one ordered call before
        # locking expenses and shares.
        lock_container_rows(accounts=[from_account, to_account])
        share_filter = GroupShare.objects.filter(
            expense__group=group,
            expense__payer_member=to_member,
            debtor_member=from_member,
            status__in=(GroupShare.Status.ACCEPTED, GroupShare.Status.RESOLVED),
            settled_amount__lt=F("amount"),
        )
        expense_ids = sorted(
            set(share_filter.values_list("expense_id", flat=True))
        )
        if expense_ids:
            list(
                GroupExpense.objects.select_for_update()
                .filter(pk__in=expense_ids)
                .order_by("pk")
            )
        # BUG-075: lock the shares being allocated so two concurrent
        # settlements cannot allocate the same quota twice.
        shares = (
            share_filter.select_for_update()
            .select_related("expense")
            .order_by("expense__date", "expense__id", "id")
        )
        for share in shares:
            if remaining <= ZERO:
                break
            pay = min(share.remaining, remaining)
            share.settled_amount = money(share.settled_amount + pay)
            share.save(update_fields=("settled_amount",))
            if share.expense.locked_at is None:
                share.expense.locked_at = timezone.now()
                share.expense.save(update_fields=("locked_at", "updated_at"))
            remaining = money(remaining - pay)
            allocated = money(allocated + pay)
        credit = money(amount - allocated)
        out_movement = _create_personal_movement(
            from_member.user,
            kind=Transaction.Kind.EXPENSE,
            amount=amount,
            day=day,
            description=f"Pareggiamento gruppo {group.name} → {to_member.display_name}",
            account=from_account,
            signed=-amount,
            group_reference=group,
        )
        in_movement = _create_personal_movement(
            to_member.user,
            kind=Transaction.Kind.INCOME,
            amount=amount,
            day=day,
            description=f"Pareggiamento gruppo {group.name} ← {from_member.display_name}",
            account=to_account,
            signed=amount,
            group_reference=group,
        )
        settlement = GroupSettlement.objects.create(
            group=group,
            from_member=from_member,
            to_member=to_member,
            from_name=from_member.display_name,
            to_name=to_member.display_name,
            amount=amount,
            date=day,
            note=note,
            credit_amount=credit,
            created_by=actor.user,
            personal_transaction_out=out_movement,
            personal_transaction_in=in_movement,
        )
        _notify(
            to_member.user,
            group,
            "group_settlement",
            f"{from_member.display_name} ha pagato {amount:.2f}.",
        )
        _notify(
            from_member.user,
            group,
            "group_settlement",
            f"Pareggiamento registrato: {amount:.2f}.",
        )
    return settlement


# --------------------------------------------------------------------------- #
# Richieste di cassa dal conto di gruppo
# --------------------------------------------------------------------------- #


def create_cash_request(
    group: Group,
    member: GroupMember,
    *,
    kind: str,
    account: Account,
    amount,
    day: date,
    description: str = "",
    expense: GroupExpense | None = None,
) -> GroupCashRequest:
    if account.group_id != group.id:
        raise _error("account", "Il conto non appartiene al gruppo.")
    if account.archived:
        raise _error("account", "Il conto di gruppo è archiviato.")
    if kind not in GroupCashRequest.Kind.values:
        raise _error("kind", "Tipo di richiesta non valido.")
    amount = money(amount)
    if amount <= ZERO:
        raise _error("amount", "L'importo deve essere maggiore di zero.")
    if kind == GroupCashRequest.Kind.REIMBURSEMENT:
        if (
            expense is None
            or expense.source != GroupExpense.Source.PERSONAL
            or expense.payer_member_id != member.pk
        ):
            raise _error(
                "expense",
                "Il rimborso deve riferirsi a una spesa personale del membro.",
            )
    personal = _member_personal_account(member, field="personal_account")
    accounts_to_lock = [account, personal]
    if (
        kind == GroupCashRequest.Kind.REIMBURSEMENT
        and expense is not None
        and expense.account_id
    ):
        expense_account = Account.all_objects.filter(
            pk=expense.account_id
        ).first()
        if expense_account is not None:
            accounts_to_lock.append(expense_account)
    with db_transaction.atomic():
        # BE-GRP-09: lock every involved account once, in pk order.
        lock_container_rows(accounts=accounts_to_lock)
        if kind == GroupCashRequest.Kind.REIMBURSEMENT:
            locked_expense = (
                GroupExpense.objects.select_for_update()
                .filter(pk=expense.pk)
                .first()
            )
            if locked_expense is None:
                raise _error(
                    "expense",
                    "La spesa collegata al rimborso non esiste più.",
                )
            if (
                locked_expense.group_id != group.id
                or locked_expense.source != GroupExpense.Source.PERSONAL
                or locked_expense.payer_member_id != member.pk
            ):
                raise _error(
                    "expense",
                    "Il rimborso deve riferirsi a una spesa personale del membro.",
                )
            expense = locked_expense
            # BE-GRP-03: check the ceiling under the expense row lock.
            already = _reimbursement_committed(expense)
            if money(already + amount) > expense.amount:
                raise _error(
                    "amount", "Il rimborso supera l'importo della spesa."
                )
        request = GroupCashRequest.objects.create(
            group=group,
            kind=kind,
            account=account,
            member=member,
            expense=expense,
            amount=amount,
            date=day,
            description=description,
            created_by=member.user,
        )
        is_admin = member.role in (
            GroupMember.Role.PERMANENT_ADMIN,
            GroupMember.Role.ADMIN,
        )
        if is_admin:
            approve_cash_request(request, member)
        else:
            _notify_admins(
                group,
                "group_cash_request",
                f"Nuova richiesta di {kind} da {amount:.2f}.",
            )
    return request


def approve_cash_request(
    request: GroupCashRequest, actor: GroupMember
) -> GroupCashRequest:
    _require_admin(actor)
    if request.status != GroupCashRequest.Status.PENDING:
        raise _error("request", "La richiesta non è più in attesa.")
    original_request = request
    member = request.member
    if member is None:
        raise _error("request", "Il membro della richiesta non è più disponibile.")
    account = request.account
    if account is None:
        raise _error("account", "Il conto di gruppo non è disponibile.")
    personal = _member_personal_account(member, field="personal_account")
    accounts_to_lock = [account, personal]
    if request.kind == GroupCashRequest.Kind.REIMBURSEMENT and request.expense_id:
        expense_account_id = (
            GroupExpense.objects.filter(pk=request.expense_id)
            .values_list("account_id", flat=True)
            .first()
        )
        if expense_account_id:
            expense_account = Account.all_objects.filter(
                pk=expense_account_id
            ).first()
            if expense_account is not None:
                accounts_to_lock.append(expense_account)
    with db_transaction.atomic():
        # BE-GRP-09: lock every involved account in a single ordered call
        # before the request and expense rows.
        lock_container_rows(accounts=accounts_to_lock)
        # BUG-075: lock the request row and recompute the payment from
        # the locked state, so concurrent approvals cannot pay twice.
        locked = GroupCashRequest.objects.select_for_update().select_related(
            "group", "member__user", "account", "expense"
        ).get(pk=request.pk)
        if locked.status != GroupCashRequest.Status.PENDING:
            raise _error("request", "La richiesta non è più in attesa.")
        request = locked
        member = request.member
        if member is None:
            raise _error(
                "request", "Il membro della richiesta non è più disponibile."
            )
        account = request.account
        if account is None or account.archived:
            raise _error("account", "Il conto di gruppo non è disponibile.")
        personal = _member_personal_account(
            member, field="personal_account"
        )
        if request.kind == GroupCashRequest.Kind.REIMBURSEMENT:
            older = GroupCashRequest.objects.filter(
                group=request.group,
                account=account,
                kind=GroupCashRequest.Kind.REIMBURSEMENT,
                status=GroupCashRequest.Status.PENDING,
                created_at__lt=request.created_at,
            ).exclude(pk=request.pk).exists()
            if older:
                raise _error(
                    "request",
                    "Approva prima il rimborso più vecchio (ordine FIFO).",
                )
            if request.expense_id is None:
                raise _error(
                    "expense",
                    "La spesa collegata al rimborso non esiste più.",
                )
            expense = (
                GroupExpense.objects.select_for_update()
                .filter(pk=request.expense_id)
                .first()
            )
            if expense is None:
                raise _error(
                    "expense",
                    "La spesa collegata al rimborso non esiste più.",
                )
            if (
                expense.group_id != request.group_id
                or expense.source != GroupExpense.Source.PERSONAL
                or expense.payer_member_id != request.member_id
            ):
                raise _error(
                    "expense",
                    "Il rimborso deve riferirsi a una spesa personale del membro.",
                )
            # BE-GRP-03: verify the ceiling under the expense lock.
            committed = _reimbursement_committed(
                expense, exclude_request=request
            )
            if money(committed + request.amount) > expense.amount:
                raise _error(
                    "amount", "Il rimborso supera l'importo della spesa."
                )
        available = account.balance
        outstanding = money(request.amount - request.paid_amount)
        if request.kind == GroupCashRequest.Kind.WITHDRAWAL:
            if available < outstanding:
                raise _error(
                    "account",
                    "Saldo del conto di gruppo insufficiente per il prelievo.",
                    "insufficient_funds",
                )
            pay = outstanding
        else:
            pay = min(available, outstanding)
            if pay <= ZERO:
                raise _error(
                    "account",
                    "Saldo del conto di gruppo insufficiente per il rimborso.",
                    "insufficient_funds",
                )
        group_movement = _create_group_movement(
            request.group,
            kind=(
                Transaction.Kind.GROUP_WITHDRAWAL
                if request.kind == GroupCashRequest.Kind.WITHDRAWAL
                else Transaction.Kind.GROUP_REIMBURSEMENT
            ),
            amount=pay,
            day=request.date,
            description=request.description or "Uscita dal conto di gruppo",
            lines=[(account, -pay)],
        )
        personal_movement = _create_personal_movement(
            request.member.user,
            kind=Transaction.Kind.INCOME,
            amount=pay,
            day=request.date,
            description=request.description
            or f"Uscita dal gruppo {request.group.name}",
            account=personal,
            signed=pay,
            group_reference=request.group,
        )
        request.paid_amount = money(request.paid_amount + pay)
        request.approved_by = actor.user
        request.approved_at = timezone.now()
        request.group_transaction = group_movement
        request.personal_transaction = personal_movement
        if request.paid_amount >= request.amount:
            request.status = GroupCashRequest.Status.PAID
        request.save(
            update_fields=(
                "paid_amount",
                "approved_by",
                "approved_at",
                "group_transaction",
                "personal_transaction",
                "status",
            )
        )
        _notify(
            request.member.user,
            request.group,
            "group_cash_paid",
            f"Pagamento dal gruppo: {pay:.2f}.",
        )
    # Reflect the locked-row outcome on the caller's instance (e.g. the
    # admin-immediate path in create_cash_request returns this object).
    if original_request is not request:
        for field in (
            "paid_amount",
            "approved_by",
            "approved_at",
            "group_transaction",
            "personal_transaction",
            "status",
        ):
            setattr(original_request, field, getattr(request, field))
        return original_request
    return request


def reject_cash_request(
    request: GroupCashRequest, actor: GroupMember, note: str = ""
) -> GroupCashRequest:
    _require_admin(actor)
    if request.status != GroupCashRequest.Status.PENDING:
        raise _error("request", "La richiesta non è più in attesa.")
    with db_transaction.atomic():
        locked = GroupCashRequest.objects.select_for_update().get(pk=request.pk)
        if locked.status != GroupCashRequest.Status.PENDING:
            raise _error("request", "La richiesta non è più in attesa.")
        locked.status = GroupCashRequest.Status.REJECTED
        locked.approved_by = actor.user
        locked.approved_at = timezone.now()
        locked.description = (locked.description + " " + note).strip()[:255]
        locked.save(
            update_fields=("status", "approved_by", "approved_at", "description")
        )
        request = locked
    _notify(
        request.member.user,
        request.group,
        "group_cash_rejected",
        "Richiesta dal gruppo rifiutata.",
    )
    return request


def cancel_cash_request(
    request: GroupCashRequest, actor: GroupMember
) -> GroupCashRequest:
    if request.member_id != actor.pk and actor.role not in (
        GroupMember.Role.PERMANENT_ADMIN,
        GroupMember.Role.ADMIN,
    ):
        raise _error("request", "Non puoi annullare questa richiesta.")
    if request.status != GroupCashRequest.Status.PENDING:
        raise _error("request", "La richiesta non è più in attesa.")
    with db_transaction.atomic():
        locked = GroupCashRequest.objects.select_for_update().get(pk=request.pk)
        if locked.status != GroupCashRequest.Status.PENDING:
            raise _error("request", "La richiesta non è più in attesa.")
        locked.status = GroupCashRequest.Status.CANCELLED
        locked.save(update_fields=("status",))
        request = locked
    return request
