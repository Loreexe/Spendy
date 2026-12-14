"""API dei gruppi: membri, conti, spese, pareggiamenti e richieste di cassa."""
from __future__ import annotations

from django.contrib.auth import get_user_model
from django.db.models import Count, Q
from django.utils import timezone
from rest_framework import status
from rest_framework.exceptions import PermissionDenied, ValidationError
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from .groups import (
    _get_group_account,
    _get_personal_account,
    _member_for_user,
    accept_invitation,
    approve_cash_request,
    approve_group_expense,
    cancel_cash_request,
    create_cash_request,
    create_group,
    create_group_account,
    create_group_expense,
    create_settlement,
    decline_invitation,
    delete_group,
    delete_group_account,
    delete_group_expense,
    get_group_for_user,
    group_accounts_with_balances,
    group_balances,
    invite_member,
    leave_group,
    reject_cash_request,
    reject_group_expense,
    remove_member,
    respond_share,
    resolve_share,
    revoke_invitation,
    topup_group_account,
    transfer_group_accounts,
    transfer_permanent_admin,
    update_group,
    update_group_account,
    update_group_expense,
    update_member,
)
from .group_serializers import (
    GroupAccountCreateSerializer,
    GroupAccountSerializer,
    GroupAccountUpdateSerializer,
    GroupCashRequestCreateSerializer,
    GroupCashRequestSerializer,
    GroupCreateSerializer,
    GroupExpenseCreateSerializer,
    GroupExpenseSerializer,
    GroupExpenseUpdateSerializer,
    GroupInvitationAcceptSerializer,
    GroupInvitationSerializer,
    GroupInviteSerializer,
    GroupMemberSerializer,
    GroupMemberUpdateSerializer,
    GroupNotificationSerializer,
    GroupSerializer,
    GroupSettlementCreateSerializer,
    GroupSettlementSerializer,
    GroupShareResolveSerializer,
    GroupShareResponseSerializer,
    GroupShareSerializer,
    GroupTopupSerializer,
    GroupTransferSerializer,
    GroupUpdateSerializer,
)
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
from .serializers import TransactionSerializer

User = get_user_model()


class GroupAPIView(APIView):
    permission_classes = [IsAuthenticated]

    def access(self, request, pk):
        return get_group_for_user(request.user, pk)

    def get_share(self, group, share_id) -> GroupShare:
        try:
            return GroupShare.objects.select_related(
                "expense__group", "expense__payer_member", "debtor_member__user"
            ).get(pk=share_id, expense__group=group)
        except (TypeError, ValueError, GroupShare.DoesNotExist) as exc:
            raise ValidationError({"detail": "Quota non trovata."}) from exc

    def get_expense(self, group, expense_id) -> GroupExpense:
        try:
            return GroupExpense.objects.select_related(
                "payer_member__user", "account", "created_by"
            ).prefetch_related("shares").get(pk=expense_id, group=group)
        except (TypeError, ValueError, GroupExpense.DoesNotExist) as exc:
            raise ValidationError({"detail": "Spesa non trovata."}) from exc

    def get_cash_request(self, group, request_id) -> GroupCashRequest:
        try:
            return GroupCashRequest.objects.select_related(
                "member__user", "account", "expense"
            ).get(pk=request_id, group=group)
        except (TypeError, ValueError, GroupCashRequest.DoesNotExist) as exc:
            raise ValidationError({"detail": "Richiesta non trovata."}) from exc


class GroupListCreateView(GroupAPIView):
    def get(self, request):
        memberships = list(
            GroupMember.objects.filter(
                user=request.user, left_at__isnull=True
            ).select_related("group")
        )
        members = {member.group_id: member for member in memberships}
        queryset = (
            Group.objects.filter(pk__in=members)
            .select_related("default_account", "created_by")
            .annotate(
                member_count=Count(
                    "members",
                    filter=Q(members__left_at__isnull=True),
                )
            )
            .order_by("name", "id")
        )
        data = []
        for group in queryset:
            serializer = GroupSerializer(
                group,
                context={"request": request, "member": members.get(group.id)},
            )
            data.append(serializer.data)
        return Response({"groups": data})

    def post(self, request):
        serializer = GroupCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        group = create_group(request.user, serializer.validated_data["name"])
        member = GroupMember.objects.get(group=group, user=request.user)
        return Response(
            GroupSerializer(
                group, context={"request": request, "member": member}
            ).data,
            status=status.HTTP_201_CREATED,
        )


class GroupInvitationInboxView(GroupAPIView):
    def get(self, request):
        now = timezone.now()
        GroupInvitation.objects.filter(
            invited_user=request.user,
            status=GroupInvitation.Status.PENDING,
            expires_at__lt=now,
        ).update(
            status=GroupInvitation.Status.EXPIRED,
            responded_at=now,
        )
        invitations = GroupInvitation.objects.filter(
            invited_user=request.user,
            status=GroupInvitation.Status.PENDING,
        ).select_related("group", "invited_by", "invited_user")
        return Response(
            {
                "invitations": GroupInvitationSerializer(
                    invitations, many=True
                ).data
            }
        )


class GroupInvitationAcceptView(GroupAPIView):
    def post(self, request, pk):
        serializer = GroupInvitationAcceptSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        personal_account_id = serializer.validated_data.get("personal_account_id")
        member = accept_invitation(request.user, pk, personal_account_id)
        return Response(
            GroupMemberSerializer(
                member, context={"request": request}
            ).data,
            status=status.HTTP_201_CREATED,
        )


class GroupInvitationDeclineView(GroupAPIView):
    def post(self, request, pk):
        invitation = decline_invitation(request.user, pk)
        return Response(GroupInvitationSerializer(invitation).data)


class GroupDetailView(GroupAPIView):
    def get(self, request, pk):
        group, member = self.access(request, pk)
        data = GroupSerializer(
            group, context={"request": request, "member": member}
        ).data
        data["members"] = GroupMemberSerializer(
            group.members.select_related("user", "personal_account").all(),
            many=True,
            context={"request": request},
        ).data
        accounts = list(group_accounts_with_balances(group))
        data["accounts"] = GroupAccountSerializer(accounts, many=True).data
        data["balances"] = group_balances(group, accounts=accounts)
        return Response(data)

    def patch(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupUpdateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        group = update_group(group, member, serializer.validated_data)
        return Response(
            GroupSerializer(
                group, context={"request": request, "member": member}
            ).data
        )

    def delete(self, request, pk):
        group, member = self.access(request, pk)
        delete_group(group, member)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupMemberListInviteView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        members = group.members.select_related(
            "user", "personal_account"
        ).order_by("joined_at", "id")
        return Response(
            {
                "members": GroupMemberSerializer(
                    members, many=True, context={"request": request}
                ).data
            }
        )

    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupInviteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        queryset = User.objects.filter(status=User.Status.ACTIVE)
        if data.get("user_id"):
            queryset = queryset.filter(pk=data["user_id"])
        elif data.get("username"):
            queryset = queryset.filter(username__iexact=data["username"].strip())
        elif data.get("email"):
            queryset = queryset.filter(email__iexact=data["email"].strip())
        else:
            raise ValidationError({"detail": "Indica user_id, username o email."})
        user = queryset.first()
        if user is None:
            raise ValidationError({"detail": "Utente non trovato."})
        invitation = invite_member(group, member, user)
        return Response(
            GroupInvitationSerializer(invitation).data,
            status=status.HTTP_201_CREATED,
        )


class GroupMemberDetailView(GroupAPIView):
    def _target(self, group, member_id):
        try:
            return group.members.select_related("user", "personal_account").get(
                pk=member_id
            )
        except (TypeError, ValueError, GroupMember.DoesNotExist) as exc:
            raise ValidationError({"detail": "Membro non trovato."}) from exc

    def patch(self, request, pk, member_id):
        group, member = self.access(request, pk)
        target = self._target(group, member_id)
        serializer = GroupMemberUpdateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        target = update_member(group, member, target, serializer.validated_data)
        return Response(
            GroupMemberSerializer(target, context={"request": request}).data
        )

    def delete(self, request, pk, member_id):
        group, member = self.access(request, pk)
        target = self._target(group, member_id)
        remove_member(group, member, target)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupLeaveView(GroupAPIView):
    def post(self, request, pk):
        group, member = self.access(request, pk)
        leave_group(group, member)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupTransferAdminView(GroupAPIView):
    def post(self, request, pk):
        group, member = self.access(request, pk)
        member_id = request.data.get("member_id")
        try:
            target = group.members.select_related("user").get(
                pk=member_id, left_at__isnull=True
            )
        except (TypeError, ValueError, GroupMember.DoesNotExist) as exc:
            raise ValidationError({"detail": "Membro non trovato."}) from exc
        transfer_permanent_admin(group, member, target)
        return Response({"detail": "Ruolo trasferito."})


class GroupInvitationListView(GroupAPIView):
    def get(self, request, pk):
        group, member = self.access(request, pk)
        if member.role not in (
            GroupMember.Role.PERMANENT_ADMIN,
            GroupMember.Role.ADMIN,
        ):
            raise PermissionDenied("Serve un amministratore del gruppo.")
        invitations = group.invitations.select_related(
            "invited_user", "invited_by"
        ).filter(status=GroupInvitation.Status.PENDING)
        return Response(
            {"invitations": GroupInvitationSerializer(invitations, many=True).data}
        )


class GroupInvitationRevokeView(GroupAPIView):
    def post(self, request, pk, invitation_id):
        group, member = self.access(request, pk)
        revoke_invitation(group, member, invitation_id)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupAccountListCreateView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        accounts = group_accounts_with_balances(group)
        return Response(
            {"accounts": GroupAccountSerializer(accounts, many=True).data}
        )

    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupAccountCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        account = create_group_account(
            group,
            member,
            name=data["name"],
            type_=data.get("type", Account.Type.OTHER),
            color=data.get("color", ""),
        )
        return Response(
            GroupAccountSerializer(account).data, status=status.HTTP_201_CREATED
        )


class GroupAccountDetailView(GroupAPIView):
    def _account(self, group, account_id):
        try:
            return Account.all_objects.get(pk=account_id, group=group)
        except (TypeError, ValueError, Account.DoesNotExist) as exc:
            raise ValidationError({"detail": "Conto non trovato."}) from exc

    def patch(self, request, pk, account_id):
        group, member = self.access(request, pk)
        account = self._account(group, account_id)
        serializer = GroupAccountUpdateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        account = update_group_account(
            group, member, account, serializer.validated_data
        )
        return Response(GroupAccountSerializer(account).data)

    def delete(self, request, pk, account_id):
        group, member = self.access(request, pk)
        account = self._account(group, account_id)
        delete_group_account(group, member, account)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupAccountTopupView(GroupAPIView):
    def post(self, request, pk, account_id):
        group, member = self.access(request, pk)
        account = _get_group_account(group, account_id)
        serializer = GroupTopupSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        personal = None
        if data.get("personal_account_id"):
            personal = _get_personal_account(
                member.user, data["personal_account_id"]
            )
        result = topup_group_account(
            group,
            member,
            account,
            amount=data["amount"],
            day=data["date"],
            description=data.get("description", ""),
            personal_account=personal,
        )
        return Response(
            {
                "account": GroupAccountSerializer(account).data,
                "transaction": result["transaction"].id,
            },
            status=status.HTTP_201_CREATED,
        )


class GroupTransferView(GroupAPIView):
    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupTransferSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        from_account = _get_group_account(group, data["from_account_id"])
        to_account = _get_group_account(group, data["to_account_id"])
        movement = transfer_group_accounts(
            group,
            member,
            from_account,
            to_account,
            amount=data["amount"],
            day=data["date"],
            description=data.get("description", ""),
        )
        return Response(
            {"transaction": movement.id}, status=status.HTTP_201_CREATED
        )


class GroupExpenseListCreateView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        expenses = (
            GroupExpense.objects.filter(group=group)
            .select_related("payer_member", "account", "created_by")
            .prefetch_related("shares")
        )
        return Response(
            {"expenses": GroupExpenseSerializer(expenses, many=True).data}
        )

    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupExpenseCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        account = None
        if data.get("source") == GroupExpense.Source.PERSONAL:
            if data.get("account_id"):
                account = _get_personal_account(
                    member.user, data["account_id"]
                )
        else:
            if data.get("account_id"):
                account = _get_group_account(group, data["account_id"])
        expense = create_group_expense(
            group,
            member,
            source=data["source"],
            amount=data["amount"],
            day=data["date"],
            description=data.get("description", ""),
            account=account,
            shares=[
                dict(spec) for spec in data.get("shares", [])
            ],
        )
        return Response(
            GroupExpenseSerializer(expense).data,
            status=status.HTTP_201_CREATED,
        )


class GroupExpenseDetailView(GroupAPIView):
    def get(self, request, pk, expense_id):
        group, _member = self.access(request, pk)
        return Response(
            GroupExpenseSerializer(self.get_expense(group, expense_id)).data
        )

    def patch(self, request, pk, expense_id):
        group, member = self.access(request, pk)
        expense = self.get_expense(group, expense_id)
        serializer = GroupExpenseUpdateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        payload = dict(serializer.validated_data)
        if "shares" not in request.data:
            payload.pop("shares", None)
        expense = update_group_expense(expense, member, payload)
        return Response(GroupExpenseSerializer(expense).data)

    def delete(self, request, pk, expense_id):
        group, member = self.access(request, pk)
        expense = self.get_expense(group, expense_id)
        delete_group_expense(expense, member)
        return Response(status=status.HTTP_204_NO_CONTENT)


class GroupExpenseApproveView(GroupAPIView):
    def post(self, request, pk, expense_id):
        group, member = self.access(request, pk)
        expense = self.get_expense(group, expense_id)
        expense = approve_group_expense(expense, member)
        return Response(GroupExpenseSerializer(expense).data)


class GroupExpenseRejectView(GroupAPIView):
    def post(self, request, pk, expense_id):
        group, member = self.access(request, pk)
        expense = self.get_expense(group, expense_id)
        expense = reject_group_expense(
            expense, member, request.data.get("note", "") or ""
        )
        return Response(GroupExpenseSerializer(expense).data)


class GroupShareResponseView(GroupAPIView):
    def patch(self, request, pk, share_id):
        group, member = self.access(request, pk)
        share = self.get_share(group, share_id)
        serializer = GroupShareResponseSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        share = respond_share(
            share,
            member,
            serializer.validated_data["status"],
            serializer.validated_data.get("note", ""),
        )
        return Response(GroupShareSerializer(share).data)


class GroupShareResolveView(GroupAPIView):
    def post(self, request, pk, share_id):
        group, member = self.access(request, pk)
        share = self.get_share(group, share_id)
        serializer = GroupShareResolveSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        share = resolve_share(
            share,
            member,
            serializer.validated_data["resolution"],
            amount=serializer.validated_data.get("amount"),
            note=serializer.validated_data.get("note", ""),
        )
        return Response(GroupShareSerializer(share).data)


class GroupBalanceView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        return Response(group_balances(group))


class GroupSettlementListCreateView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        settlements = GroupSettlement.objects.filter(group=group).order_by(
            "-date", "-id"
        )
        return Response(
            {"settlements": GroupSettlementSerializer(settlements, many=True).data}
        )

    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupSettlementCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        try:
            from_member = group.members.select_related("user").get(
                pk=data["from_member_id"], left_at__isnull=True
            )
            to_member = group.members.select_related("user").get(
                pk=data["to_member_id"], left_at__isnull=True
            )
        except (TypeError, ValueError, GroupMember.DoesNotExist) as exc:
            raise ValidationError({"detail": "Membro non trovato."}) from exc
        from_account = (
            _get_personal_account(
                from_member.user, data.get("from_account_id")
            )
            if data.get("from_account_id")
            else None
        )
        to_account = (
            _get_personal_account(to_member.user, data.get("to_account_id"))
            if data.get("to_account_id")
            else None
        )
        settlement = create_settlement(
            group,
            member,
            from_member=from_member,
            to_member=to_member,
            amount=data["amount"],
            day=data["date"],
            note=data.get("note", ""),
            from_account=from_account,
            to_account=to_account,
        )
        return Response(
            GroupSettlementSerializer(settlement).data,
            status=status.HTTP_201_CREATED,
        )


class GroupCashRequestListCreateView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        requests = GroupCashRequest.objects.filter(group=group).order_by(
            "created_at", "id"
        )
        return Response(
            {"requests": GroupCashRequestSerializer(requests, many=True).data}
        )

    def post(self, request, pk):
        group, member = self.access(request, pk)
        serializer = GroupCashRequestCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        account = _get_group_account(group, data["account_id"])
        expense = None
        if data.get("expense_id"):
            expense = self.get_expense(group, data["expense_id"])
        cash = create_cash_request(
            group,
            member,
            kind=data["kind"],
            account=account,
            amount=data["amount"],
            day=data["date"],
            description=data.get("description", ""),
            expense=expense,
        )
        return Response(
            GroupCashRequestSerializer(cash).data,
            status=status.HTTP_201_CREATED,
        )


class GroupCashRequestApproveView(GroupAPIView):
    def post(self, request, pk, request_id):
        group, member = self.access(request, pk)
        cash = self.get_cash_request(group, request_id)
        cash = approve_cash_request(cash, member)
        return Response(GroupCashRequestSerializer(cash).data)


class GroupCashRequestRejectView(GroupAPIView):
    def post(self, request, pk, request_id):
        group, member = self.access(request, pk)
        cash = self.get_cash_request(group, request_id)
        cash = reject_cash_request(cash, member, request.data.get("note", ""))
        return Response(GroupCashRequestSerializer(cash).data)


class GroupCashRequestCancelView(GroupAPIView):
    def post(self, request, pk, request_id):
        group, member = self.access(request, pk)
        cash = self.get_cash_request(group, request_id)
        cash = cancel_cash_request(cash, member)
        return Response(GroupCashRequestSerializer(cash).data)


class GroupMovementListView(GroupAPIView):
    def get(self, request, pk):
        group, _member = self.access(request, pk)
        movements = (
            Transaction.all_objects.filter(group=group, is_deleted=False)
            .select_related("category", "investment_operation__position")
            .prefetch_related("lines__account", "lines__savings")
            .order_by("-date", "-time", "-id")
        )
        return Response(
            {"movements": TransactionSerializer(movements, many=True).data}
        )


class GroupNotificationListView(GroupAPIView):
    def get(self, request):
        group_id = request.query_params.get("group")
        queryset = GroupNotification.objects.filter(
            user=request.user
        ).select_related("group")
        if group_id:
            try:
                group_id = int(group_id)
            except (TypeError, ValueError):
                raise ValidationError(
                    {"group": "Il parametro group deve essere un numero."}
                )
            queryset = queryset.filter(group_id=group_id)
        return Response(
            {"notifications": GroupNotificationSerializer(queryset, many=True).data}
        )

    def post(self, request):
        queryset = GroupNotification.objects.filter(user=request.user)
        if "ids" in request.data:
            ids = request.data.get("ids")
            if not isinstance(ids, list):
                raise ValidationError(
                    {"ids": "Il campo ids deve essere una lista di interi."}
                )
            cleaned = []
            for value in ids:
                if isinstance(value, bool) or not isinstance(value, int):
                    raise ValidationError(
                        {"ids": "Il campo ids deve essere una lista di interi."}
                    )
                cleaned.append(value)
            # A present empty list marks no notification; only an omitted
            # ``ids`` means mark-all.
            if not cleaned:
                return Response({"read": True})
            queryset = queryset.filter(pk__in=cleaned)
        queryset.update(read_at=timezone.now())
        return Response({"read": True})
