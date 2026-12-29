package com.opus.ide.screens.project;

import android.view.View;

/**
 * Arrasto da pill pelo nome/fundo da barra: unico
 * caminho que grava a ancora (via placement), com
 * rebase se girar no meio do arrasto.
 */
    final class PreviewFloatingDrag
            implements View.OnTouchListener {
        private final PreviewFloatingUnit owner;

        PreviewFloatingDrag(PreviewFloatingUnit owner) {
            this.owner = owner;
        }
        private float downX;
        private float downY;
        private int startLeft;
        private int startTop;
        private int startParentWidth;
        private int startParentHeight;

        @Override public boolean onTouch(View v,
                android.view.MotionEvent event) {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    owner.dragging = true;
                    downX = event.getRawX();
                    downY = event.getRawY();
                    // Margem já projetada, não getLeft():
                    // logo após girar, o layout pode ainda
                    // não ter aplicado a projeção e getLeft
                    // seria pixel da orientação anterior,
                    // arrastando a âncora nova a partir dele.
                    startLeft = owner.positioned
                            ? owner.params.leftMargin
                            : owner.floating.getLeft();
                    startTop = owner.positioned
                            ? owner.params.topMargin
                            : owner.floating.getTop();
                    startParentWidth = owner.parent == null
                            ? 0 : owner.parent.getWidth();
                    startParentHeight = owner.parent == null
                            ? 0 : owner.parent.getHeight();
                    owner.floating.bringToFront();
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (owner.parent != null
                            && (owner.parent.getWidth()
                                            != startParentWidth
                                    || owner.parent.getHeight()
                                            != startParentHeight)) {
                        // Rotação no meio do arrasto: pixel
                        // inicial é da orientação velha.
                        // Rebasa no lugar atual em vez de
                        // gravar âncora errada no pai novo;
                        // a projeção pendente roda ao soltar.
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startLeft = owner.floating.getLeft();
                        startTop = owner.floating.getTop();
                        startParentWidth = owner.parent.getWidth();
                        startParentHeight = owner.parent.getHeight();
                        return true;
                    }
                    owner.placement.dragMove(startLeft
                                    + (int) (event.getRawX()
                                            - downX),
                            startTop
                                    + (int) (event.getRawY()
                                            - downY));
                    return true;
                default:
                    owner.dragging = false;
                    if (owner.pendingProject) {
                        owner.pendingProject = false;
                        owner.placement.reclamp();
                    }
                    return true;
            }
        }
    }
