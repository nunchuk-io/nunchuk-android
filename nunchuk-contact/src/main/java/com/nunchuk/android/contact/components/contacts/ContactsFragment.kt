/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.contact.components.contacts

import android.os.Bundle
import android.text.SpannableString
import android.text.style.UnderlineSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView.VERTICAL
import com.nunchuk.android.contact.R
import com.nunchuk.android.contact.databinding.FragmentContactsBinding
import com.nunchuk.android.core.base.BaseFragment
import com.nunchuk.android.core.util.hideLoading
import com.nunchuk.android.core.util.showError
import com.nunchuk.android.core.util.showLoading
import com.nunchuk.android.model.Contact
import com.nunchuk.android.nav.ContactNavigator
import com.nunchuk.android.widget.NCDeleteConfirmationDialog
import com.nunchuk.android.widget.NCToastMessage
import com.nunchuk.android.widget.NCWarningDialog
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class ContactsFragment : BaseFragment<FragmentContactsBinding>() {

    private val viewModel: ContactsViewModel by activityViewModels()

    private lateinit var adapter: ContactsAdapter

    private var emptyStateView: View? = null

    override fun initializeBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ) = FragmentContactsBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupViews()

        observeEvent()
        childFragmentManager.setFragmentResultListener(ContactNavigator.ADD_CONTACTS_DISMISSED_KEY, viewLifecycleOwner) { _, _ ->
            viewModel.retrieveContacts()
        }
        childFragmentManager.setFragmentResultListener(ContactNavigator.PENDING_CONTACTS_DISMISSED_KEY, viewLifecycleOwner) { _, _ ->
            viewModel.retrieveContacts()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.retrieveContacts()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        emptyStateView = null
    }

    private fun setupViews() {
        adapter = ContactsAdapter(deleteContact = {
            NCWarningDialog(requireActivity()).showDialog(
                message = getString(R.string.nc_remove_contact_confirm),
                onYesClick = {
                    viewModel.deleteContact(it)
                }
            )
        }, listener = {})
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext(), VERTICAL, false)
        binding.recyclerView.adapter = adapter
        binding.fab.setOnClickListener {
            navigator.openAddContactsScreen(childFragmentManager)
        }
        binding.viewAll.setOnClickListener {
            navigator.openPendingContactsScreen(childFragmentManager)
        }

        setEmptyState()

        emptyStateView?.findViewById<View>(R.id.btnAddContacts)?.setOnClickListener {
            navigator.openAddContactsScreen(childFragmentManager)
        }
    }

    private fun setEmptyState() {
        emptyStateView = binding.viewStubEmptyState.inflate()
        emptyStateView?.findViewById<TextView>(R.id.tvEmptyStateDes)?.text =
            getString(R.string.nc_contact_no_contact)
        emptyStateView?.findViewById<ImageView>(R.id.ivContactAdd)
            ?.setImageResource(R.drawable.ic_contact_add)
    }

    private fun observeEvent() {
        viewModel.state.observe(viewLifecycleOwner, ::handleState)
        viewModel.event.observe(viewLifecycleOwner, ::handleEvent)
    }

    private fun handleEvent(contactsEvent: ContactsEvent) {
        when (contactsEvent) {
            is ContactsEvent.Loading -> {
                if (contactsEvent.loading) {
                    showLoading()
                } else {
                    hideLoading()
                }
            }
            is ContactsEvent.Error -> {
                showError(contactsEvent.message)
            }
        }
    }

    private fun handleState(state: ContactsState) {
        updateContacts(state)
        updatePendingContacts(state)
    }

    private fun updateContacts(state: ContactsState) {
        adapter.items = state.contacts
        emptyStateView?.isVisible = state.pendingContacts.isEmpty() && state.contacts.isEmpty()
    }

    private fun bindPendingContact(contact: Contact) {
        binding.email.text = if (contact.isLoginInPrimaryKey()) contact.name else contact.email
        binding.avatar.text = "${contact.name.first()}"
    }

    private fun updatePendingContacts(state: ContactsState) {
        val hasPendingContacts = state.pendingContacts.isNotEmpty()
        binding.pendingContacts.isVisible = hasPendingContacts
        binding.viewAll.isVisible = hasPendingContacts
        val viewAllText: SpannableString = if (state.receivedContactRequestCount > 0) {
            SpannableString("${getString(R.string.nc_contact_view_all)} ${state.receivedContactRequestCount}")
        } else {
            SpannableString(getString(R.string.nc_contact_view_all))
        }
        viewAllText.setSpan(UnderlineSpan(), 0, viewAllText.length, 0)
        binding.viewAll.text = viewAllText
        if (hasPendingContacts) {
            bindPendingContact(state.pendingContacts.first())
        }
    }

    companion object {
        fun newInstance() = ContactsFragment()
    }

}