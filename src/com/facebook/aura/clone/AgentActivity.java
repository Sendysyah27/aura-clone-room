package com.facebook.aura.clone;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class AgentActivity extends Activity {

    private Store store;
    private LinearLayout list;
    private EditText nameField;
    private EditText taskField;
    private Spinner slotSpinner;
    private Button saveBtn;
    private long editingId = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        LinearLayout root = Ui.screen(this);
        root.addView(Ui.title(this, "Agent"));
        root.addView(Ui.dim(this, "Tiap agent: nama, tugas/role, dan slot akun Muse yang dipakai saat bicara di room."));

        LinearLayout form = Ui.card(this);
        nameField = Ui.field(this, "Nama agent (mis. Planner)", false);
        taskField = Ui.field(this, "Tugas / role agent ini (instruksi tetapnya di room)", true);
        slotSpinner = new Spinner(this);
        slotSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, slotLabels()));
        form.addView(Ui.dim(this, "Slot akun Muse:"));
        form.addView(slotSpinner);
        form.addView(nameField);
        form.addView(taskField);
        saveBtn = Ui.primary(this, "Simpan Agent");
        saveBtn.setOnClickListener(v -> saveFromForm());
        form.addView(saveBtn);
        Button cancel = Ui.ghost(this, "Batal Edit");
        cancel.setOnClickListener(v -> clearForm());
        form.addView(cancel);
        root.addView(form);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(Ui.scrollWith(this, root));
    }

    private List<String> slotLabels() {
        List<String> out = new ArrayList<>();
        for (Store.Slot s : store.slots()) {
            String name = (s.label == null || s.label.isEmpty()) ? "Slot " + s.idx : "Slot " + s.idx + " — " + s.label;
            out.add(name + (s.logged ? " ✓" : " (belum login)"));
        }
        return out;
    }

    private void saveFromForm() {
        String name = nameField.getText().toString().trim();
        String task = taskField.getText().toString().trim();
        if (name.isEmpty()) { Toast.makeText(this, "Nama agent wajib diisi", Toast.LENGTH_SHORT).show(); return; }
        if (task.isEmpty()) { Toast.makeText(this, "Tugas/role agent wajib diisi", Toast.LENGTH_SHORT).show(); return; }
        Store.Agent a = new Store.Agent();
        a.id = editingId;
        a.name = name;
        a.task = task;
        a.slotIdx = slotSpinner.getSelectedItemPosition() + 1;
        store.saveAgent(a);
        Toast.makeText(this, "Agent tersimpan", Toast.LENGTH_SHORT).show();
        clearForm();
        rebuild();
    }

    private void clearForm() {
        editingId = 0;
        nameField.setText("");
        taskField.setText("");
        slotSpinner.setSelection(0);
        saveBtn.setText("Simpan Agent");
    }

    @Override
    protected void onResume() {
        super.onResume();
        slotSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, slotLabels()));
        rebuild();
    }

    private void rebuild() {
        list.removeAllViews();
        List<Store.Agent> agents = store.agents();
        if (agents.isEmpty()) {
            list.addView(Ui.dim(this, "Belum ada agent. Isi form di atas."));
            return;
        }
        for (Store.Agent a : agents) {
            LinearLayout card = Ui.card(this);
            card.addView(Ui.body(this, a.name + "  •  Slot " + a.slotIdx
                    + (store.isSlotLogged(a.slotIdx) ? " ✓" : " (slot belum login)")));
            card.addView(Ui.dim(this, a.task));
            Button edit = Ui.ghost(this, "Edit");
            edit.setOnClickListener(v -> {
                editingId = a.id;
                nameField.setText(a.name);
                taskField.setText(a.task);
                slotSpinner.setSelection(Math.max(0, a.slotIdx - 1));
                saveBtn.setText("Simpan Perubahan: " + a.name);
            });
            card.addView(edit);
            Button del = Ui.danger(this, "Hapus");
            del.setOnClickListener(v -> {
                store.deleteAgent(a.id);
                if (editingId == a.id) clearForm();
                rebuild();
            });
            card.addView(del);
            list.addView(card);
        }
    }

    @Override
    protected void onDestroy() {
        if (store != null) store.closeQuietly();
        super.onDestroy();
    }
}
