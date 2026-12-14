"""Serializzatori per gruppi e spese condivise."""
from __future__ import annotations

from decimal import Decimal

from rest_framework import serializers

from .models import (
    Account,
    Group,
    GroupCashRequest,
    GroupExpense,
    GroupInvitation,
    GroupMember,
    GroupNotification,
    GroupSettlement,
    GroupShare,
    Transaction,
)


_MISSING = object()


def money(value) -> str | None:
    if value is None:
        return None
    return f"{Decimal(value):.2f}"


class GroupMemberSerializer(serializers.ModelSerializer):
    username = serializers.CharField(source="user.username", read_only=True)
    display_name = serializers.CharField(read_only=True)
    role_label = serializers.CharField(source="get_role_display", read_only=True)
    personal_account = serializers.SerializerMethodField()
    personal_account_name = serializers.SerializerMethodField()
    is_active = serializers.BooleanField(read_only=True)

    class Meta:
        model = GroupMember
        fields = (
            "id",
            "user",
            "username",
            "display_name",
            "role",
            "role_label",
            "personal_account",
            "personal_account_name",
            "joined_at",
            "left_at",
            "is_active",
        )

    def _own(self, obj: GroupMember) -> bool:
        request = self.context.get("request")
        return bool(request and request.user.id == obj.user_id)

    def get_personal_account(self, obj: GroupMember):
        return obj.personal_account_id if self._own(obj) else None

    def get_personal_account_name(self, obj: GroupMember):
        if not self._own(obj):
            return None
        return obj.personal_account.name if obj.personal_account else None


class GroupSerializer(serializers.ModelSerializer):
    role = serializers.SerializerMethodField()
    member_count = serializers.SerializerMethodField()
    default_account = serializers.SerializerMethodField()
    created_by_name = serializers.SerializerMethodField()

    class Meta:
        model = Group
        fields = (
            "id",
            "uuid",
            "name",
            "created_by",
            "created_by_name",
            "default_account",
            "role",
            "member_count",
            "created_at",
            "updated_at",
        )

    def _member(self, obj: Group) -> GroupMember | None:
        member = self.context.get("member")
        if member is not None:
            return member
        request = self.context.get("request")
        if request is None:
            return None
        return GroupMember.objects.filter(
            group=obj, user=request.user, left_at__isnull=True
        ).first()

    def get_role(self, obj: Group) -> str | None:
        member = self._member(obj)
        return member.role if member else None

    def get_member_count(self, obj: Group) -> int:
        annotated = getattr(obj, "member_count", _MISSING)
        if annotated is not _MISSING:
            return annotated
        return obj.members.filter(left_at__isnull=True).count()

    def get_default_account(self, obj: Group):
        account = obj.default_account
        if account is None:
            return None
        return {"id": account.id, "name": account.name}

    def get_created_by_name(self, obj: Group) -> str:
        user = obj.created_by
        if user is None:
            return ""
        return user.get_full_name() or user.username or user.email


class GroupInvitationSerializer(serializers.ModelSerializer):
    group_name = serializers.CharField(source="group.name", read_only=True)
    invited_by_name = serializers.SerializerMethodField()
    invited_user_name = serializers.SerializerMethodField()

    class Meta:
        model = GroupInvitation
        fields = (
            "id",
            "group",
            "group_name",
            "invited_user",
            "invited_user_name",
            "invited_by",
            "invited_by_name",
            "status",
            "created_at",
            "expires_at",
            "responded_at",
        )

    def get_invited_by_name(self, obj) -> str:
        user = obj.invited_by
        return user.get_full_name() or user.username if user else ""

    def get_invited_user_name(self, obj) -> str:
        user = obj.invited_user
        return user.get_full_name() or user.username if user else ""


class GroupAccountSerializer(serializers.ModelSerializer):
    balance = serializers.SerializerMethodField()
    has_movements = serializers.SerializerMethodField()
    type_label = serializers.CharField(source="get_type_display", read_only=True)

    class Meta:
        model = Account
        fields = (
            "id",
            "uuid",
            "name",
            "type",
            "type_label",
            "color",
            "archived",
            "balance",
            "has_movements",
            "created_at",
            "updated_at",
        )

    def get_balance(self, obj: Account) -> str:
        annotated = getattr(obj, "balance_total", _MISSING)
        value = obj.balance if annotated is _MISSING else annotated
        return money(Decimal("0.00") if value is None else value)

    def get_has_movements(self, obj: Account) -> bool:
        annotated = getattr(obj, "has_movements_flag", _MISSING)
        if annotated is not _MISSING:
            return bool(annotated)
        return Transaction.all_objects.filter(lines__account=obj).exists()


class GroupShareSerializer(serializers.ModelSerializer):
    debtor_member_id = serializers.SerializerMethodField()
    remaining = serializers.SerializerMethodField()
    status_label = serializers.CharField(source="get_status_display", read_only=True)

    class Meta:
        model = GroupShare
        fields = (
            "id",
            "expense",
            "debtor_member_id",
            "debtor_name",
            "amount",
            "settled_amount",
            "remaining",
            "status",
            "status_label",
            "response_note",
            "resolution",
            "resolved_at",
            "created_at",
            "responded_at",
        )

    def get_debtor_member_id(self, obj: GroupShare):
        return obj.debtor_member_id

    def get_remaining(self, obj: GroupShare) -> str:
        return money(obj.remaining)


class GroupExpenseSerializer(serializers.ModelSerializer):
    shares = GroupShareSerializer(many=True, read_only=True)
    payer_member_id = serializers.SerializerMethodField()
    account_id = serializers.SerializerMethodField()
    account_name = serializers.SerializerMethodField()
    source_label = serializers.CharField(source="get_source_display", read_only=True)
    status_label = serializers.CharField(source="get_status_display", read_only=True)
    is_locked = serializers.BooleanField(read_only=True)
    created_by_name = serializers.SerializerMethodField()

    class Meta:
        model = GroupExpense
        fields = (
            "id",
            "source",
            "source_label",
            "status",
            "status_label",
            "amount",
            "date",
            "description",
            "payer_member_id",
            "payer_name",
            "account_id",
            "account_name",
            "is_locked",
            "locked_at",
            "created_by",
            "created_by_name",
            "approved_at",
            "shares",
            "created_at",
            "updated_at",
        )

    def get_payer_member_id(self, obj: GroupExpense):
        return obj.payer_member_id

    def get_account_id(self, obj: GroupExpense):
        if obj.source == GroupExpense.Source.GROUP:
            return obj.account_id
        return None

    def get_account_name(self, obj: GroupExpense):
        if obj.source == GroupExpense.Source.GROUP:
            return obj.account_name
        return ""

    def get_created_by_name(self, obj) -> str:
        user = obj.created_by
        return user.get_full_name() or user.username if user else ""


class GroupSettlementSerializer(serializers.ModelSerializer):
    from_member_id = serializers.SerializerMethodField()
    to_member_id = serializers.SerializerMethodField()

    class Meta:
        model = GroupSettlement
        fields = (
            "id",
            "from_member_id",
            "from_name",
            "to_member_id",
            "to_name",
            "amount",
            "credit_amount",
            "date",
            "note",
            "created_at",
        )

    def get_from_member_id(self, obj):
        return obj.from_member_id

    def get_to_member_id(self, obj):
        return obj.to_member_id


class GroupCashRequestSerializer(serializers.ModelSerializer):
    member_id = serializers.SerializerMethodField()
    account_id = serializers.SerializerMethodField()
    expense_id = serializers.SerializerMethodField()
    kind_label = serializers.CharField(source="get_kind_display", read_only=True)
    status_label = serializers.CharField(source="get_status_display", read_only=True)

    class Meta:
        model = GroupCashRequest
        fields = (
            "id",
            "kind",
            "kind_label",
            "status",
            "status_label",
            "account_id",
            "member_id",
            "expense_id",
            "amount",
            "paid_amount",
            "date",
            "description",
            "created_by",
            "approved_at",
            "created_at",
        )

    def get_member_id(self, obj):
        return obj.member_id

    def get_account_id(self, obj):
        return obj.account_id

    def get_expense_id(self, obj):
        return obj.expense_id


class GroupNotificationSerializer(serializers.ModelSerializer):
    group_name = serializers.CharField(source="group.name", read_only=True)
    is_read = serializers.SerializerMethodField()

    class Meta:
        model = GroupNotification
        fields = (
            "id",
            "group",
            "group_name",
            "kind",
            "message",
            "read_at",
            "is_read",
            "created_at",
        )

    def get_is_read(self, obj) -> bool:
        return obj.read_at is not None


class GroupCreateSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100)


class GroupUpdateSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100, required=False)
    default_account_id = serializers.IntegerField(required=False, allow_null=True)


class GroupInviteSerializer(serializers.Serializer):
    user_id = serializers.IntegerField(required=False)
    username = serializers.CharField(required=False, allow_blank=True)
    email = serializers.EmailField(required=False, allow_blank=True)


class GroupInvitationAcceptSerializer(serializers.Serializer):
    personal_account_id = serializers.IntegerField(
        required=False, allow_null=True
    )


class GroupMemberUpdateSerializer(serializers.Serializer):
    role = serializers.ChoiceField(
        choices=(GroupMember.Role.ADMIN, GroupMember.Role.USER), required=False
    )
    personal_account_id = serializers.IntegerField(
        required=False, allow_null=True
    )


class GroupAccountCreateSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100)
    type = serializers.ChoiceField(
        choices=Account.Type.choices, required=False, default=Account.Type.OTHER
    )
    color = serializers.CharField(max_length=16, required=False, allow_blank=True)


class GroupAccountUpdateSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100, required=False)
    type = serializers.ChoiceField(choices=Account.Type.choices, required=False)
    color = serializers.CharField(max_length=16, required=False, allow_blank=True)
    archived = serializers.BooleanField(required=False)


class GroupTopupSerializer(serializers.Serializer):
    amount = serializers.DecimalField(max_digits=12, decimal_places=2)
    date = serializers.DateField()
    description = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )
    personal_account_id = serializers.IntegerField(required=False, allow_null=True)


class GroupTransferSerializer(serializers.Serializer):
    from_account_id = serializers.IntegerField()
    to_account_id = serializers.IntegerField()
    amount = serializers.DecimalField(max_digits=12, decimal_places=2)
    date = serializers.DateField()
    description = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )


class GroupShareSpecSerializer(serializers.Serializer):
    member_id = serializers.IntegerField()
    mode = serializers.ChoiceField(
        choices=("fixed", "percent", "equal"), default="fixed"
    )
    value = serializers.DecimalField(
        max_digits=12, decimal_places=4, required=False, allow_null=True
    )


class GroupExpenseCreateSerializer(serializers.Serializer):
    source = serializers.ChoiceField(choices=GroupExpense.Source.choices)
    amount = serializers.DecimalField(max_digits=12, decimal_places=2)
    date = serializers.DateField()
    description = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )
    account_id = serializers.IntegerField(required=False, allow_null=True)
    shares = GroupShareSpecSerializer(many=True, required=False)


class GroupExpenseUpdateSerializer(serializers.Serializer):
    amount = serializers.DecimalField(
        max_digits=12, decimal_places=2, required=False
    )
    date = serializers.DateField(required=False)
    description = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )
    shares = GroupShareSpecSerializer(many=True, required=False)


class GroupShareResponseSerializer(serializers.Serializer):
    status = serializers.ChoiceField(
        choices=(
            GroupShare.Status.ACCEPTED,
            GroupShare.Status.REJECTED,
            GroupShare.Status.CONTESTED,
        )
    )
    note = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )


class GroupShareResolveSerializer(serializers.Serializer):
    resolution = serializers.ChoiceField(choices=GroupShare.Resolution.choices)
    amount = serializers.DecimalField(
        max_digits=12, decimal_places=2, required=False, allow_null=True
    )
    note = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )


class GroupSettlementCreateSerializer(serializers.Serializer):
    from_member_id = serializers.IntegerField()
    to_member_id = serializers.IntegerField()
    amount = serializers.DecimalField(max_digits=12, decimal_places=2)
    date = serializers.DateField()
    note = serializers.CharField(max_length=255, required=False, allow_blank=True)
    from_account_id = serializers.IntegerField(required=False, allow_null=True)
    to_account_id = serializers.IntegerField(required=False, allow_null=True)


class GroupCashRequestCreateSerializer(serializers.Serializer):
    kind = serializers.ChoiceField(choices=GroupCashRequest.Kind.choices)
    account_id = serializers.IntegerField()
    amount = serializers.DecimalField(max_digits=12, decimal_places=2)
    date = serializers.DateField()
    description = serializers.CharField(
        max_length=255, required=False, allow_blank=True
    )
    expense_id = serializers.IntegerField(required=False, allow_null=True)
