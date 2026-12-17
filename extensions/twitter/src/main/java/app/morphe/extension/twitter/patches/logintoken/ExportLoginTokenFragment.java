/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.twitter.patches.logintoken;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Fragment;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

/**
 * BOS security: token export is removed. The OAuth token/secret must never be
 * written to the clipboard or a plaintext file. Import remains available via
 * the login screen. This screen only lists accounts, behind FLAG_SECURE.
 */
@SuppressWarnings("deprecation")
public class ExportLoginTokenFragment extends Fragment {

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(ResourceUtils.getIdentifier(ResourceType.LAYOUT,
                "fragment_export_token"), container, false);
    }

    @Override
    public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() != null) {
            getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        Spinner spinner = view.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "spinner"));
        AccountManager accountManager = AccountManager.get(getContext());
        Account[] accounts = accountManager.getAccountsByType("com.twitter.android.auth.login");
        spinner.setAdapter(new AccountArrayAdapter(getContext(),
                android.R.layout.simple_spinner_dropdown_item, accounts));

        // Export buttons stay hidden and disabled: no clipboard/file export.
        for (String id : new String[]{"copy_button", "save_to_file_button"}) {
            Button button = view.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, id));
            if (button != null) {
                button.setVisibility(View.GONE);
                button.setEnabled(false);
                button.setOnClickListener(null);
            }
        }

        if (accounts.length == 0) {
            spinner.setVisibility(View.GONE);
            view.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "no_accounts_message"))
                    .setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onDestroyView() {
        if (getActivity() != null) {
            getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        super.onDestroyView();
    }

    private static class AccountArrayAdapter extends ArrayAdapter<Account> {
        public AccountArrayAdapter(@NonNull android.content.Context context, int resource,
                                   @NonNull Account[] accounts) {
            super(context, resource, accounts);
        }

        @NonNull
        @Override
        public View getView(int position, View convertView, @NonNull ViewGroup parent) {
            TextView view = (TextView) super.getView(position, convertView, parent);
            view.setText(getItem(position).name);
            return view;
        }

        @Override
        public View getDropDownView(int position, View convertView, @NonNull ViewGroup parent) {
            TextView view = (TextView) super.getDropDownView(position, convertView, parent);
            view.setText(getItem(position).name);
            return view;
        }
    }
}
