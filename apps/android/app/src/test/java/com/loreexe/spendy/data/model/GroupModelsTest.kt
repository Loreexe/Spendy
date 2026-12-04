package com.loreexe.spendy.data.model

import com.loreexe.spendy.data.remote.SpendyJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupModelsTest {
    @Test
    fun parsesGroupDetailWithNullableFields() {
        val json = """
            {
              "id": 1,
              "uuid": "abc",
              "name": "Casa Vacanze",
              "created_by": 2,
              "created_by_name": "Demo",
              "default_account": null,
              "role": "permanent_admin",
              "member_count": 3,
              "created_at": "2026-12-04T10:00:00Z",
              "updated_at": "2026-12-04T10:00:00Z",
              "members": [
                {
                  "id": 1,
                  "user": 2,
                  "username": "demo",
                  "display_name": "Demo Utente",
                  "role": "permanent_admin",
                  "role_label": "Admin permanente",
                  "personal_account": null,
                  "personal_account_name": null,
                  "joined_at": "2026-12-04T10:00:00Z",
                  "left_at": null,
                  "is_active": true
                }
              ],
              "accounts": [],
              "balances": {
                "members": [
                  {
                    "member_id": 1,
                    "display_name": "Demo Utente",
                    "user_id": 2,
                    "owed_to_me": "0.00",
                    "i_owe": "0.00",
                    "net": "0.00",
                    "credit": "0.00"
                  }
                ],
                "pairwise": [],
                "accounts": [],
                "total": "0.00"
              }
            }
        """.trimIndent()

        val dto = SpendyJson.decodeFromString<GroupDetailDto>(json)
        assertEquals("Casa Vacanze", dto.name)
        assertEquals(1, dto.members.size)
        assertEquals("permanent_admin", dto.role)
        assertTrue(dto.balances.members.first().userId == 2)
    }

    @Test
    fun parsesExpenseSharesAndNullAccount() {
        val json = """
            {
              "id": 4,
              "source": "personal",
              "source_label": "Conto personale",
              "status": "approved",
              "status_label": "Approvata",
              "amount": "50.00",
              "date": "2026-12-04",
              "description": "Spesa",
              "payer_member_id": 1,
              "payer_name": "Demo",
              "account_id": null,
              "account_name": "",
              "is_locked": false,
              "locked_at": null,
              "created_by": 2,
              "created_by_name": "Demo",
              "approved_at": null,
              "shares": [
                {
                  "id": 5,
                  "expense": 4,
                  "debtor_member_id": 2,
                  "debtor_name": "Utente 2",
                  "amount": "10.00",
                  "settled_amount": "0.00",
                  "remaining": "10.00",
                  "status": "pending",
                  "status_label": "In attesa",
                  "response_note": "",
                  "resolution": "",
                  "resolved_at": null,
                  "created_at": "2026-12-04T10:00:00Z",
                  "responded_at": null
                }
              ],
              "created_at": "2026-12-04T10:00:00Z",
              "updated_at": "2026-12-04T10:00:00Z"
            }
        """.trimIndent()

        val dto = SpendyJson.decodeFromString<GroupExpenseDto>(json)
        assertEquals(null, dto.accountId)
        assertEquals(1, dto.shares.size)
        assertEquals("pending", dto.shares.first().status)
    }
}
